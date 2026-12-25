package io.pfaulabs.deslop.jvm.flow;

import io.pfaulabs.deslop.jvm.flow.FlowProgram.Caller;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap; // determinism: lookup only
import java.util.HashSet; // determinism: lookup only
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/// Which methods ask a database or another server before they return, and through which calls.
public final class Remote {
    /// Who is asked.
    public enum Kind {
        DATABASE,
        SERVER
    }

    /// What the program says about its own types, by annotations that this package does not know.
    public interface Types {
        /// The kind that the methods of an interface without an implementation in the program ask, or null.
        @Nullable Kind kindOf(String type);

        /// Whether the method keeps its results, so that most calls ask nobody.
        boolean isCached(String method);
    }

    private static final List<String> DATABASE = List.of(
            "com.baomidou.mybatisplus.extension.service.IService#",
            "com.baomidou.mybatisplus.core.mapper.BaseMapper#",
            "jakarta.persistence.EntityManager#find(",
            "jakarta.persistence.EntityManager#merge(",
            "jakarta.persistence.Query#execute",
            "jakarta.persistence.Query#getResult",
            "jakarta.persistence.Query#getSingleResult",
            "jakarta.persistence.TypedQuery#getResult",
            "jakarta.persistence.TypedQuery#getSingleResult",
            "java.sql.PreparedStatement#execute",
            "java.sql.Statement#execute",
            "javax.persistence.EntityManager#find(",
            "javax.persistence.EntityManager#merge(",
            "javax.persistence.Query#execute",
            "javax.persistence.Query#getResult",
            "javax.persistence.Query#getSingleResult",
            "javax.persistence.TypedQuery#getResult",
            "javax.persistence.TypedQuery#getSingleResult",
            "org.hibernate.query.Query#list(",
            "org.hibernate.query.Query#uniqueResult",
            "org.jdbi.v3.core.result.ResultIterable#",
            "org.jdbi.v3.core.statement.Update#execute(",
            "org.jooq.Query#execute(",
            "org.jooq.ResultQuery#fetch",
            "org.springframework.data.mongodb.core.MongoOperations#",
            "org.springframework.data.mongodb.core.MongoTemplate#",
            "org.springframework.jdbc.core.JdbcOperations#",
            "org.springframework.jdbc.core.JdbcTemplate#",
            "org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations#",
            "org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate#",
            "org.springframework.jdbc.core.simple.JdbcClient.MappedQuerySpec#",
            "org.springframework.jdbc.core.simple.JdbcClient.ResultQuerySpec#",
            "org.springframework.jdbc.core.simple.JdbcClient.StatementSpec#update(");

    private static final List<String> SERVER = List.of(
            "java.net.HttpURLConnection#getInputStream(",
            "java.net.HttpURLConnection#getResponseCode(",
            "java.net.URL#openStream(",
            "java.net.URLConnection#getInputStream(",
            "java.net.http.HttpClient#send(",
            "okhttp3.Call#execute(",
            "org.apache.hc.client5.http.classic.HttpClient#execute(",
            "org.apache.hc.client5.http.impl.classic.CloseableHttpClient#execute(",
            "org.apache.http.client.HttpClient#execute(",
            "org.apache.http.impl.client.CloseableHttpClient#execute(",
            "org.springframework.mail.javamail.JavaMailSender#send(",
            "org.springframework.mail.MailSender#send(",
            "org.springframework.web.client.RestClient.RequestHeadersSpec#exchange(",
            "org.springframework.web.client.RestClient.ResponseSpec#",
            "org.springframework.web.client.RestOperations#",
            "org.springframework.web.client.RestTemplate#delete(",
            "org.springframework.web.client.RestTemplate#exchange(",
            "org.springframework.web.client.RestTemplate#execute(",
            "org.springframework.web.client.RestTemplate#get",
            "org.springframework.web.client.RestTemplate#p",
            "retrofit2.Call#execute(");

    /// Calls on these types that only prepare something.
    private static final Set<String> PREPARES = Set.of(
            "getDataSource",
            "getJdbcOperations",
            "getJdbcTemplate",
            "getMessageConverters",
            "getInterceptors",
            "onStatus",
            "getOne",
            "getReference",
            "getReferenceById",
            "flush",
            "getConverter",
            "getCollectionName");

    private static final List<String> WRITES = List.of(
            "add",
            "batchUpdate",
            "create",
            "delete",
            "insert",
            "merge",
            "persist",
            "remove",
            "save",
            "store",
            "update",
            "upload",
            "upsert");

    private static final int MAX_CALLS = 5;

    private final FlowProgram program;
    private final Functions functions;
    private final Types types;
    /// The call on the way to the nearest request, by the key of the method.
    private final Map<Kind, Map<String, Caller>> next = new EnumMap<>(Kind.class);
    /// What runs a method before it returns, by the key of the method that is run.
    private final Map<String, List<Caller>> runBy = new HashMap<>();

    public Remote(FlowProgram program, Functions functions, Types types) {
        this.program = program;
        this.functions = functions;
        this.types = types;
        for (var method : program.methods()) {
            for (var i : method.code()) {
                run(method, i)
                        .forEach(m -> runBy.computeIfAbsent(m.key(), k -> new ArrayList<>())
                                .add(new Caller(method, i)));
            }
        }
        for (var kind : Kind.values()) {
            next.put(kind, search(kind));
        }
    }

    /// Whom the call itself asks, or null.
    public @Nullable Kind kindOf(Instruction call) {
        if (!call.isCall() || !program.targets(call).isEmpty() || PREPARES.contains(call.name())) {
            return null;
        }
        if (DATABASE.stream().anyMatch(call.symbol()::startsWith)) {
            return Kind.DATABASE;
        }
        if (SERVER.stream().anyMatch(call.symbol()::startsWith)) {
            return Kind.SERVER;
        }
        var receiver = call.receiverType();
        return call.symbol().startsWith("java.lang.Object#") ? null : types.kindOf(receiver);
    }

    /// Whether a way to the database ends in a change of what it holds.
    public static boolean isWrite(List<Caller> way) {
        // `execute` runs any statement, so the methods that lead to it have to say what it does.
        return way.stream()
                .flatMap(step -> Stream.of(step.call().name(), step.method().name()))
                .anyMatch(name -> WRITES.stream().anyMatch(name::startsWith));
    }

    /// The calls from one of a method to a change of the database that it leads to, or an empty list.
    public List<Caller> wayToChange(Method method, Instruction call) {
        var seen = new HashSet<String>();
        var pending = new ArrayDeque<List<Caller>>();
        pending.add(List.of(new Caller(method, call)));
        while (!pending.isEmpty()) {
            var way = pending.remove();
            var last = way.get(way.size() - 1);
            if (kindOf(last.call()) == Kind.DATABASE && isWrite(List.of(last))) {
                return way;
            }
            if (way.size() < MAX_CALLS) {
                for (var target : run(last.method(), last.call())) {
                    if (seen.add(target.key())) {
                        for (var i : target.code()) {
                            var further = new ArrayList<>(way);
                            further.add(new Caller(target, i));
                            pending.add(List.copyOf(further));
                        }
                    }
                }
            }
        }
        return List.of();
    }

    /// The calls from one of a method to the request that it leads to, or an empty list if it leads to none.
    public List<Caller> way(Method method, Kind kind, Instruction call) {
        if (kindOf(call) == kind) {
            return List.of(new Caller(method, call));
        }
        for (var target : run(method, call)) {
            var further = way(target, kind);
            if (!further.isEmpty() && further.size() < MAX_CALLS) {
                var way = new ArrayList<Caller>();
                way.add(new Caller(method, call));
                way.addAll(further);
                return List.copyOf(way);
            }
        }
        return List.of();
    }

    /// The calls from a method to the nearest request that it leads to, or an empty list.
    public List<Caller> way(Method method, Kind kind) {
        var known = next.getOrDefault(kind, Map.of());
        var way = new ArrayList<Caller>();
        for (var step = known.get(method.key()); step != null && way.size() <= MAX_CALLS; ) {
            way.add(step);
            var target = nearest(run(step.method(), step.call()), known);
            step = target == null ? null : known.get(target.key());
        }
        return List.copyOf(way);
    }

    private static @Nullable Method nearest(List<Method> methods, Map<String, Caller> known) {
        return methods.stream()
                .filter(m -> known.containsKey(m.key()))
                .findFirst()
                .orElse(null);
    }

    private Map<String, Caller> search(Kind kind) {
        var found = new HashMap<String, Caller>();
        var pending = new ArrayDeque<Method>();
        for (var method : program.methods()) {
            method.code().stream().filter(i -> kindOf(i) == kind).findFirst().ifPresent(i -> {
                found.put(method.key(), new Caller(method, i));
                pending.add(method);
            });
        }
        while (!pending.isEmpty()) {
            var method = pending.remove();
            if (types.isCached(method.key())) {
                continue;
            }
            for (var caller : runBy.getOrDefault(method.key(), List.of())) {
                if (found.putIfAbsent(caller.method().key(), caller) == null) {
                    pending.add(caller.method());
                }
            }
        }
        return found;
    }

    /// The methods that an instruction runs before the next one, without those that rarely ask because of a cache.
    private List<Method> run(Method method, Instruction i) {
        return i.name().equals("computeIfAbsent")
                ? List.of()
                : functions.startedBy(method, i).stream()
                        .filter(t -> !types.isCached(t.key()))
                        .toList();
    }
}
