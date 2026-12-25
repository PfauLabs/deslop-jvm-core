package io.pfaulabs.deslop.jvm.flow;

import io.pfaulabs.deslop.jvm.flow.FlowProgram.Caller;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap; // determinism: lookup only
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/// Follows text that someone outside of the program chooses to the calls where it can do harm.
@RequiredArgsConstructor
public final class Taint {
    /// What a text can do in the wrong place.
    public enum Danger {
        /// Becomes a part of an SQL statement.
        SQL,
        /// Decides which file is read or written.
        PATH,
        /// Runs as a command or as a script.
        COMMAND,
        /// Decides which server is asked.
        REQUEST,
        /// Decides where the browser of the user goes next.
        REDIRECT,
        /// Is read as XML, which can name files and servers to load.
        XML,
        /// Becomes objects of classes that it chooses itself.
        OBJECT
    }

    /// Where the text comes in.
    ///
    /// @param register the parameter that holds it
    /// @param at the index of the call that returns it, or [Instruction#NONE] for a parameter
    /// @param dangers what the text can do; a part of a path between two slashes cannot lead to another folder
    /// @param isWriteOnly whether it is harmless as long as nothing is written
    public record Source(Method method, int register, int at, Set<Danger> dangers, boolean isWriteOnly) {
        public Source {
            dangers = Set.copyOf(dangers);
        }
    }

    /// A way from a source to a call that acts on the text, with the calls between the two.
    public record Flow(Danger danger, Source source, Method method, Instruction sink, List<Caller> through) {}

    /// Everything that the text gets to.
    ///
    /// @param flows the calls that act on it
    /// @param reached the registers that hold it, by the key of the method
    public record Result(List<Flow> flows, Map<String, Set<Integer>> reached) {
        public Result {
            flows = List.copyOf(flows);
            reached = Collections.unmodifiableMap(reached);
        }

        public boolean holds(Method method, int register) {
            return reached.getOrDefault(method.key(), Set.of()).contains(register);
        }
    }

    private static final int MAX_CALLS = 8;
    private static final Set<Danger> ALL = Set.of(Danger.values());

    /// The ways that calls take text apart, or look it up among known ones.
    private static final Set<String> CHECKS =
            Set.of("matches", "matcher", "contains", "containsKey", "find", "test", "noneMatch", "anyMatch");

    /// Methods that make a name which no file has yet.
    private static final Pattern NAMES = Pattern.compile("(?i).*(?:random|uuid|hash|timeMillis|nanoTime|nextId)\\w*");

    /// Reading a type from its name fails for all that are not one.
    private static final Set<String> PARSERS = Set.of("valueOf", "fromString", "parse", "parseInt", "parseLong");

    /// Methods whose result still has all of the text that matters.
    private static final Set<String> KEEP_ALL = Set.of(
            "getCanonicalFile",
            "getCanonicalPath",
            "getParent",
            "normalize",
            "strip",
            "toAbsolutePath",
            "toLowerCase",
            "toPath",
            "toRealPath",
            "toString",
            "toUpperCase",
            "trim");

    private final FlowProgram program;
    private final Functions functions;
    /// What is left of the dangers of a parameter in the result, by the key of the method and the number of the
    /// parameter.
    private final Map<String, Set<Danger>> passed = new HashMap<>();
    /// The dangers that a method checks one of its parameters for, by the same key.
    private final Map<String, Set<Danger>> checked = new HashMap<>();

    /// Finds the first way from each source to each call that acts on it.
    public Result follow(Collection<Source> sources) {
        var found = new ArrayList<Flow>();
        var everywhere = new TreeMap<String, Set<Integer>>();
        for (var source : sources) {
            if (!isHarmlessParameter(source.method(), source.register())) {
                followOne(source, found, everywhere);
            }
        }
        return new Result(found, everywhere);
    }

    /// Dangerous registers of a method, and how the text got there.
    private record Visit(Method method, Map<Integer, Set<Danger>> given, List<Caller> through, boolean isReturned) {}

    private void followOne(Source source, List<Flow> found, Map<String, Set<Integer>> everywhere) {
        var seen = new TreeSet<String>();
        var reported = new TreeSet<String>();
        var pending = new ArrayDeque<Visit>();
        pending.add(new Visit(source.method(), Map.of(source.register(), source.dangers()), List.of(), true));
        while (!pending.isEmpty()) {
            var visit = pending.remove();
            var method = visit.method();
            if (!seen.add(method.key() + " " + visit.given()) || visit.through().size() > MAX_CALLS) {
                continue;
            }
            var reached = reached(method, visit.given());
            everywhere.computeIfAbsent(method.key(), k -> new TreeSet<>()).addAll(reached.keySet());
            for (var i : method.code()) {
                for (var danger : harm(method, i, reached, source.isWriteOnly())) {
                    if (reported.add(method.key() + " " + i.start() + " " + danger)) {
                        found.add(new Flow(danger, source, method, i, visit.through()));
                    }
                }
                enter(visit, i, reached, pending);
            }
            var left = passedOn(method, reached);
            if (visit.isReturned() && !left.isEmpty()) {
                for (var caller : program.callers(method)) {
                    if (caller.call().to() != Instruction.NONE) {
                        pending.add(new Visit(
                                caller.method(),
                                Map.of(caller.call().to(), left),
                                plus(visit.through(), new Caller(caller.method(), caller.call())),
                                true));
                    }
                }
            }
        }
    }

    /// Goes on in the methods and functions that an instruction gives the text to.
    private void enter(Visit visit, Instruction i, Map<Integer, Set<Danger>> reached, Collection<Visit> pending) {
        if (i.args().stream().noneMatch(reached::containsKey)) {
            return;
        }
        var way = plus(visit.through(), new Caller(visit.method(), i));
        if (i.op() == Op.LAMBDA) {
            var function = program.method(i.symbol());
            if (function != null) {
                add(pending, function, function.captured(), i.args(), reached, visit.through());
            }
            return;
        }
        if (!i.isCall() && i.op() != Op.NEW) {
            return;
        }
        for (var target : program.fewTargets(i)) {
            var offset = i.op() == Op.NEW ? 1 : 0;
            if (target.parameters().size() >= i.args().size() + offset) {
                add(
                        pending,
                        target,
                        target.parameters().subList(offset, target.parameters().size()),
                        i.args(),
                        reached,
                        way);
            }
        }
        // `names.forEach(name -> ...)`
        var receiver = i.op() == Op.CALL ? reached.get(i.arg(0)) : null;
        if (receiver != null && functions.runsItsArguments(i)) {
            for (var target : functions.givenTo(visit.method(), i)) {
                if (!target.parameters().isEmpty()) {
                    pending.add(
                            new Visit(target, Map.of(target.parameters().get(0), receiver), visit.through(), false));
                }
            }
        }
    }

    private void add(
            Collection<Visit> pending,
            Method target,
            List<Integer> parameters,
            List<Integer> args,
            Map<Integer, Set<Danger>> reached,
            List<Caller> way) {
        var given = new TreeMap<Integer, Set<Danger>>();
        for (var index = 0; index < args.size() && index < parameters.size(); index++) {
            var dangers = reached.get(args.get(index));
            var parameter = parameters.get(index);
            if (dangers != null && !isHarmlessParameter(target, parameter)) {
                given.put(parameter, dangers);
            }
        }
        if (!given.isEmpty()) {
            pending.add(new Visit(target, given, way, false));
        }
    }

    private boolean isHarmlessParameter(Method method, int register) {
        return method.locals().stream().anyMatch(l -> l.register() == register && isHarmless(l.type()));
    }

    private static List<Caller> plus(List<Caller> steps, Caller step) {
        var result = new ArrayList<>(steps);
        result.add(step);
        return List.copyOf(result);
    }

    // --- what a call does with the text

    private Set<Danger> harm(Method method, Instruction i, Map<Integer, Set<Danger>> reached, boolean isWriteOnly) {
        var result = EnumSet.noneOf(Danger.class);
        if (i.op() == Op.BINARY
                && reached.getOrDefault(i.arg(1), Set.of()).contains(Danger.REDIRECT)
                && functions.origins(method, i.arg(0)).stream()
                        .anyMatch(o -> o.op() == Op.CONSTANT && o.symbol().equals("redirect:"))) {
            // The name of a view in Spring.
            result.add(Danger.REDIRECT);
        }
        if (!i.isCall() && i.op() != Op.NEW) {
            return result;
        }
        for (var sink : TaintLibrary.sinks(i)) {
            if (sink.argument() >= i.args().size() || (isWriteOnly && !sink.isWrite())) {
                continue;
            }
            var argument = i.arg(sink.argument());
            var dangers = reached.getOrDefault(argument, Set.of());
            if (dangers.contains(sink.danger())
                    && (sink.danger() != Danger.COMMAND || isCommand(method, i, argument, reached))) {
                result.add(sink.danger());
            }
        }
        return result;
    }

    /// Whether the text decides what runs. As one argument of a fixed program it cannot, unless that is a shell.
    private boolean isCommand(Method method, Instruction call, int argument, Map<Integer, Set<Danger>> reached) {
        if (!call.symbol().startsWith("java.lang.ProcessBuilder#")) {
            return true;
        }
        for (var origin : functions.origins(method, argument)) {
            var parts = origin.op() == Op.NEW_ARRAY
                    ? method.code().stream()
                            .filter(i -> i.op() == Op.SET_ELEMENT && i.arg(0) == origin.to())
                            .map(i -> i.arg(2))
                            .toList()
                    : origin.symbol().startsWith("java.util.List#of(") ? origin.args() : List.<Integer>of();
            var isShell = parts.stream()
                    .flatMap(part -> functions.origins(method, part).stream())
                    .anyMatch(o -> o.op() == Op.CONSTANT
                            && Set.of("-c", "/c", "-Command").contains(o.symbol()));
            if (!parts.isEmpty() && (isShell || reached.containsKey(parts.get(0)))) {
                return true;
            }
        }
        return false;
    }

    // --- within one method

    /// The registers that hold something made of the given ones, without those that the method checks.
    private Map<Integer, Set<Danger>> reached(Method method, Map<Integer, Set<Danger>> given) {
        var all = spread(method, given, Map.of());
        var safe = checkedIn(method, all);
        return safe.isEmpty() ? all : spread(method, given, safe);
    }

    private Map<Integer, Set<Danger>> spread(
            Method method, Map<Integer, Set<Danger>> given, Map<Integer, Set<Danger>> safe) {
        var reached = new TreeMap<Integer, Set<Danger>>();
        given.forEach((register, dangers) -> reach(reached, register, dangers, safe));
        for (var isChanged = true; isChanged; ) {
            isChanged = false;
            for (var i : method.code()) {
                if (i.args().stream().noneMatch(reached::containsKey)) {
                    continue;
                }
                if (i.to() != Instruction.NONE && !isHarmless(i.type())) {
                    isChanged |= reach(reached, i.to(), result(method, i, reached), safe);
                }
                if (i.op() == Op.SET_ELEMENT) {
                    isChanged |= reach(reached, i.arg(0), reached.getOrDefault(i.arg(2), Set.of()), safe);
                } else if (TaintLibrary.isFilling(i)) {
                    var dangers = ofAny(i.args().subList(1, i.args().size()), reached);
                    for (var origin : functions.origins(method, i.arg(0))) {
                        isChanged |= reach(reached, origin.to(), dangers, safe);
                    }
                    isChanged |= reach(reached, i.arg(0), dangers, safe);
                }
            }
        }
        return reached;
    }

    private static boolean reach(
            Map<Integer, Set<Danger>> reached, int register, Set<Danger> dangers, Map<Integer, Set<Danger>> safe) {
        var left = EnumSet.noneOf(Danger.class);
        left.addAll(dangers);
        left.removeAll(safe.getOrDefault(register, Set.of()));
        if (left.isEmpty()) {
            return false;
        }
        var known = reached.get(register);
        if (known == null) {
            reached.put(register, left);
            return true;
        }
        return known.addAll(left);
    }

    private boolean isHarmless(String type) {
        return TaintLibrary.isHarmless(type) || program.isSubtype(type, "java.lang.Enum");
    }

    private static Set<Danger> ofAny(List<Integer> registers, Map<Integer, Set<Danger>> reached) {
        var result = EnumSet.noneOf(Danger.class);
        registers.forEach(r -> result.addAll(reached.getOrDefault(r, Set.of())));
        return result;
    }

    /// What the instruction leaves of the dangers in its result.
    private Set<Danger> result(Method method, Instruction i, Map<Integer, Set<Danger>> reached) {
        return switch (i.op()) {
            case MOVE, CAST, GET_ELEMENT, GET_FIELD -> reached.getOrDefault(i.arg(0), Set.of());
            case BINARY -> i.symbol().equals("+") ? joined(method, i, reached) : Set.of();
            case NEW, CALL, CALL_EXACT, CALL_STATIC -> ofCall(method, i, reached);
            default -> Set.of();
        };
    }

    /// Behind the name of a server, text can no longer choose the server, and behind other letters `../` is no
    /// folder.
    private Set<Danger> joined(Method method, Instruction join, Map<Integer, Set<Danger>> reached) {
        var left = join.arg(0);
        var result = ofAny(join.args(), reached);
        var isBehind = startsFixed(method, left, reached, new TreeSet<>());
        if (isBehind) {
            result.remove(Danger.REDIRECT);
            if (namesServer(method, left)) {
                result.remove(Danger.REQUEST);
            }
            if (endsWithinName(method, left, 0)) {
                result.remove(Danger.PATH);
            }
        }
        return result;
    }

    /// Whether what a register holds starts with something that the text has no part in. That stays so in a loop of
    /// `url = url + text`.
    private static boolean startsFixed(
            Method method, int register, Map<Integer, Set<Danger>> reached, Set<Integer> seen) {
        if (!reached.containsKey(register) || !seen.add(register)) {
            return true;
        }
        var writers = method.code().stream().filter(i -> i.to() == register).toList();
        return !writers.isEmpty()
                && writers.stream()
                        .allMatch(i -> (i.op() == Op.MOVE
                                        || (i.op() == Op.BINARY && i.symbol().equals("+")))
                                && startsFixed(method, i.arg(0), reached, seen));
    }

    private boolean endsWithinName(Method method, int register, int depth) {
        return depth <= MAX_CALLS
                && functions.origins(method, register).stream()
                        .anyMatch(o -> (o.op() == Op.CONSTANT && o.symbol().matches(".*[^/\\\\]"))
                                || (o.isCall() && NAMES.matcher(o.name()).matches())
                                || (o.op() == Op.BINARY && endsWithinName(method, o.arg(1), depth + 1)));
    }

    private boolean namesServer(Method method, int register) {
        var origins = functions.origins(method, register);
        return origins.isEmpty()
                || origins.stream()
                        .anyMatch(o -> o.op() != Op.CONSTANT || o.symbol().matches("\\W*\\w+://[^/]+.*|/.*"));
    }

    private Set<Danger> ofCall(Method method, Instruction i, Map<Integer, Set<Danger>> reached) {
        var targets = program.targets(i);
        if (!targets.isEmpty()) {
            var result = EnumSet.noneOf(Danger.class);
            for (var target : targets) {
                for (var parameter = 0; parameter < target.parameters().size(); parameter++) {
                    var argument = i.argumentFor(parameter);
                    if (i.op() != Op.NEW && reached.containsKey(argument)) {
                        passes(target, parameter).stream()
                                .filter(reached.get(argument)::contains)
                                .forEach(result::add);
                    }
                }
            }
            return result;
        }
        var result = EnumSet.noneOf(Danger.class);
        if (i.op() == Op.CALL && reached.containsKey(i.arg(0)) && (TaintLibrary.isCarrier(i) || isGetter(i))) {
            result.addAll(reached.get(i.arg(0)));
            if (i.name().equals("map")) {
                result.retainAll(mapped(method, i.arg(1)));
            }
        }
        if (TaintLibrary.isMaker(i)) {
            result.addAll(ofAny(i.args(), reached));
            // `base.resolve(name)` and `String.format("https://api/%s", name)`
            if (!reached.containsKey(i.args().isEmpty() ? Instruction.NONE : i.arg(0))) {
                result.remove(Danger.REQUEST);
                result.remove(Danger.REDIRECT);
            }
        }
        if (TaintLibrary.isStream(i)) {
            result.addAll(reached.getOrDefault(i.arg(0), Set.of()));
            // Only a parser makes something of the bytes of a file.
            result.retainAll(TaintLibrary.CONTENT);
        }
        result.removeAll(TaintLibrary.cleaned(i));
        removeReplaced(method, i, result);
        return result;
    }

    /// What a function leaves of the dangers of its parameter: nothing in `ids.map(id -> "?")`.
    private Set<Danger> mapped(Method method, int function) {
        var result = EnumSet.noneOf(Danger.class);
        for (var origin : functions.origins(method, function)) {
            var targets = functions.targets(origin);
            if (targets.isEmpty()) {
                return ALL;
            }
            for (var target : targets) {
                result.addAll(target.parameters().isEmpty() ? ALL : passes(target, 0));
            }
        }
        return Set.copyOf(result);
    }

    /// `getName()` of a class whose getters another tool writes.
    private boolean isGetter(Instruction i) {
        var type = program.type(Keys.owner(i.symbol()));
        return i.args().size() == 1 && type != null && type.isInProgram();
    }

    /// `name.replaceAll("[^a-z]", "")` leaves nothing to worry about.
    private void removeReplaced(Method method, Instruction i, Set<Danger> dangers) {
        if (!i.symbol().startsWith("java.lang.String#replace")) {
            return;
        }
        for (var origin : functions.origins(method, i.arg(1))) {
            var text = origin.op() == Op.CONSTANT ? origin.symbol() : "";
            if (text.startsWith("[^") || text.startsWith("\\W")) {
                dangers.clear();
            } else if (text.contains("'")) {
                dangers.remove(Danger.SQL);
            } else if (text.contains("..") || text.contains("/")) {
                dangers.remove(Danger.PATH);
            }
        }
    }

    /// What is left of the dangers of a parameter in what the method returns.
    private Set<Danger> passes(Method method, int parameter) {
        var key = method.key() + " " + parameter;
        var known = passed.get(key);
        if (known == null) {
            passed.put(key, EnumSet.noneOf(Danger.class));
            known = passedOn(method, reached(method, Map.of(method.parameters().get(parameter), ALL)));
            passed.put(key, known);
        }
        return known;
    }

    private static Set<Danger> passedOn(Method method, Map<Integer, Set<Danger>> reached) {
        var result = EnumSet.noneOf(Danger.class);
        for (var i : method.code()) {
            if (i.op() == Op.RETURN && !i.args().isEmpty()) {
                result.addAll(reached.getOrDefault(i.arg(0), Set.of()));
            }
        }
        return result;
    }

    // --- checks

    /// The dangers that the method checks its registers for. A check of a whole path also covers the name in it.
    private Map<Integer, Set<Danger>> checkedIn(Method method, Map<Integer, Set<Danger>> reached) {
        var safe = new TreeMap<Integer, Set<Danger>>();
        for (var i : method.code()) {
            if (i.isCall()) {
                for (var position = 0; position < i.args().size(); position++) {
                    if (reached.containsKey(i.arg(position))) {
                        var dangers = checks(method, i, position);
                        if (!dangers.isEmpty()) {
                            cover(method, i.arg(position), dangers, reached, safe);
                        }
                    }
                }
            }
        }
        return safe;
    }

    private static void cover(
            Method method,
            int register,
            Set<Danger> dangers,
            Map<Integer, Set<Danger>> reached,
            Map<Integer, Set<Danger>> safe) {
        var known = safe.computeIfAbsent(register, k -> EnumSet.noneOf(Danger.class));
        if (!known.addAll(dangers)) {
            return;
        }
        for (var i : method.code()) {
            if (i.to() == register && keepsAll(i)) {
                i.args().stream().filter(reached::containsKey).forEach(a -> cover(method, a, dangers, reached, safe));
            } else if (i.to() == register
                    && i.symbol().startsWith("java.net.UR")
                    && i.name().equals("getHost")) {
                // The rest of the address does not matter for which server it is.
                cover(method, i.arg(0), Set.of(Danger.REQUEST, Danger.REDIRECT), reached, safe);
            }
        }
    }

    /// Whether the result still has all of the text, so that what holds for the result holds for the text.
    private static boolean keepsAll(Instruction i) {
        return switch (i.op()) {
            case MOVE, CAST -> true;
            case BINARY -> i.symbol().equals("+");
            case NEW, CALL, CALL_STATIC ->
                (i.symbol().startsWith("java.") && TaintLibrary.isMaker(i)) || KEEP_ALL.contains(i.name());
            default -> false;
        };
    }

    /// What a call makes sure of about one of its arguments.
    private Set<Danger> checks(Method method, Instruction call, int position) {
        var name = call.name();
        var targets = program.targets(call);
        if (!targets.isEmpty()) {
            return targets.stream()
                    .filter(target -> position < target.parameters().size())
                    .flatMap(target -> checksParameter(target, position).stream())
                    .collect(Collectors.toUnmodifiableSet());
        }
        if (PARSERS.contains(name) && isHarmless(call.type())) {
            return ALL;
        }
        if (name.equals("startsWith")) {
            if (position > 0) {
                return Set.of();
            }
            // `path.startsWith(root)` keeps the file in its folder, and `url.startsWith("/")` the browser on this
            // server, but `url.startsWith("http")` and `name.startsWith("tmp")` keep nothing.
            if (!isConstant(method, call.arg(1))) {
                return Set.of(Danger.PATH, Danger.REQUEST, Danger.REDIRECT);
            }
            return namesServer(method, call.arg(1)) ? Set.of(Danger.REDIRECT) : Set.of();
        }
        if (name.startsWith("equals") && call.args().size() >= 2) {
            // `folder.equals(path.getParent())` and `known.equals(url.getHost())`
            var compared = functions.origins(method, call.arg(position)).stream()
                    .map(Instruction::symbol)
                    .toList();
            if (compared.stream().anyMatch(s -> s.startsWith("java.nio.file.Path#getParent("))) {
                return Set.of(Danger.PATH);
            }
            return compared.stream().anyMatch(s -> s.startsWith("java.net.UR") && s.contains("#getHost("))
                    ? Set.of(Danger.REQUEST, Danger.REDIRECT)
                    : Set.of();
        }
        if (!CHECKS.contains(name)) {
            return Set.of();
        }
        if (position == 0 && name.equals("contains")) {
            return functions.origins(method, call.arg(1)).stream()
                            .anyMatch(o -> o.op() == Op.CONSTANT
                                    && (o.symbol().contains("..") || o.symbol().contains("/")))
                    ? Set.of(Danger.PATH)
                    : Set.of();
        }
        return position > 0 || name.equals("matches") ? ALL : Set.of();
    }

    private boolean isConstant(Method method, int register) {
        var origins = functions.origins(method, register);
        return !origins.isEmpty() && origins.stream().allMatch(o -> o.op() == Op.CONSTANT);
    }

    /// The dangers that a method which returns yes or no, or throws, looks for in its parameter.
    private Set<Danger> checksParameter(Method method, int parameter) {
        var key = method.key() + " " + parameter;
        var known = checked.get(key);
        if (known == null) {
            checked.put(key, EnumSet.noneOf(Danger.class));
            var register = method.parameters().get(parameter);
            var reached = spread(method, Map.of(register, ALL), Map.of());
            known = checkedIn(method, reached).getOrDefault(register, Set.of());
            checked.put(key, known);
        }
        return known;
    }
}
