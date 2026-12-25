package io.pfaulabs.deslop.jvm.flow;

import io.pfaulabs.deslop.jvm.flow.Taint.Danger;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.experimental.UtilityClass;

/// What library methods do with text that came from outside: hand it on, make it harmless, or act on it.
@UtilityClass
final class TaintLibrary {
    private static final int RECEIVER = 0;
    private static final int FIRST = 1;

    /// A call that acts on one of its arguments.
    ///
    /// @param method the start of its key
    /// @param argument its position, where the receiver counts as the first one
    /// @param isWrite whether it changes files
    record Sink(Danger danger, String method, int argument, boolean isWrite) {}

    private static Sink sink(Danger danger, String method, int argument) {
        return new Sink(danger, method, argument, false);
    }

    private static Sink write(String method, int argument) {
        return new Sink(Danger.PATH, method, argument, true);
    }

    private static final List<Sink> SINKS = List.of(
            sink(Danger.SQL, "java.sql.Statement#execute", FIRST),
            sink(Danger.SQL, "java.sql.Statement#addBatch(", FIRST),
            sink(Danger.SQL, "java.sql.Connection#prepare", FIRST),
            sink(Danger.SQL, "org.springframework.jdbc.core.JdbcTemplate#", FIRST),
            sink(Danger.SQL, "org.springframework.jdbc.core.JdbcOperations#", FIRST),
            sink(Danger.SQL, "org.springframework.jdbc.core.simple.JdbcClient#sql(", FIRST),
            sink(Danger.SQL, "org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate#", FIRST),
            sink(Danger.SQL, "org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations#", FIRST),
            sink(Danger.SQL, "org.springframework.data.jpa.domain.JpaSort#unsafe(", RECEIVER),
            sink(Danger.SQL, "jakarta.persistence.EntityManager#createQuery(java.lang.String", FIRST),
            sink(Danger.SQL, "jakarta.persistence.EntityManager#createNativeQuery(", FIRST),
            sink(Danger.SQL, "javax.persistence.EntityManager#createQuery(java.lang.String", FIRST),
            sink(Danger.SQL, "javax.persistence.EntityManager#createNativeQuery(", FIRST),
            sink(Danger.SQL, "org.hibernate.query.QueryProducer#create", FIRST),
            sink(Danger.SQL, "org.hibernate.SharedSessionContract#create", FIRST),
            sink(Danger.SQL, "org.jooq.DSLContext#fetch(java.lang.String", FIRST),
            sink(Danger.SQL, "org.jooq.DSLContext#execute(java.lang.String", FIRST),
            sink(Danger.SQL, "org.jooq.DSLContext#resultQuery(java.lang.String", FIRST),
            sink(Danger.SQL, "org.jooq.impl.DSL#sql(java.lang.String", RECEIVER),
            sink(Danger.SQL, "org.jooq.impl.DSL#field(java.lang.String", RECEIVER),
            sink(Danger.SQL, "org.jooq.impl.DSL#condition(java.lang.String", RECEIVER),
            sink(Danger.SQL, "org.jdbi.v3.core.Handle#createQuery(java.lang.CharSequence", FIRST),
            sink(Danger.SQL, "org.jdbi.v3.core.Handle#createUpdate(java.lang.CharSequence", FIRST),
            sink(Danger.SQL, "org.jdbi.v3.core.Handle#createQuery(java.lang.String", FIRST),
            sink(Danger.SQL, "org.jdbi.v3.core.Handle#createUpdate(java.lang.String", FIRST),
            sink(Danger.SQL, "org.jdbi.v3.core.Handle#execute(", FIRST),
            sink(Danger.SQL, "io.vertx.sqlclient.SqlClient#query(", FIRST),
            sink(Danger.SQL, "com.baomidou.mybatisplus.core.conditions.AbstractWrapper#last(", FIRST),
            sink(Danger.SQL, "com.baomidou.mybatisplus.core.conditions.interfaces.Join#last(", FIRST),
            sink(Danger.SQL, "com.github.pagehelper.PageHelper#orderBy(", RECEIVER),
            sink(Danger.SQL, "com.github.pagehelper.page.PageMethod#orderBy(", RECEIVER),
            sink(Danger.PATH, "java.nio.file.Files#newInputStream(", RECEIVER),
            sink(Danger.PATH, "java.nio.file.Files#newBufferedReader(", RECEIVER),
            sink(Danger.PATH, "java.nio.file.Files#readString(", RECEIVER),
            sink(Danger.PATH, "java.nio.file.Files#readAll", RECEIVER),
            sink(Danger.PATH, "java.nio.file.Files#lines(", RECEIVER),
            sink(Danger.PATH, "java.nio.file.Files#copy(java.nio.file.Path", RECEIVER),
            sink(Danger.PATH, "java.io.FileInputStream#<init>(java.", RECEIVER),
            sink(Danger.PATH, "java.io.FileReader#<init>(java.", RECEIVER),
            sink(Danger.PATH, "java.io.RandomAccessFile#<init>(", RECEIVER),
            sink(Danger.PATH, "org.springframework.core.io.FileSystemResource#<init>(java.", RECEIVER),
            write("java.nio.file.Files#copy(java.io.InputStream", 1),
            write("java.nio.file.Files#copy(java.nio.file.Path,java.nio.file.Path", 1),
            write("java.nio.file.Files#move(", 1),
            write("java.nio.file.Files#newOutputStream(", RECEIVER),
            write("java.nio.file.Files#newBufferedWriter(", RECEIVER),
            write("java.nio.file.Files#write", RECEIVER),
            write("java.nio.file.Files#delete", RECEIVER),
            write("java.nio.file.Files#createFile(", RECEIVER),
            write("java.nio.file.Files#createDirector", RECEIVER),
            write("java.io.FileOutputStream#<init>(java.", RECEIVER),
            write("java.io.FileWriter#<init>(java.", RECEIVER),
            write("java.io.PrintWriter#<init>(java.lang.String", RECEIVER),
            write("java.io.PrintWriter#<init>(java.io.File", RECEIVER),
            write("java.io.File#delete(", RECEIVER),
            write("java.io.File#mkdir", RECEIVER),
            write("java.io.File#createNewFile(", RECEIVER),
            write("java.io.File#renameTo(", FIRST),
            write("org.springframework.web.multipart.MultipartFile#transferTo(", FIRST),
            sink(Danger.COMMAND, "java.lang.Runtime#exec(", FIRST),
            sink(Danger.COMMAND, "java.lang.ProcessBuilder#<init>(", RECEIVER),
            sink(Danger.COMMAND, "java.lang.ProcessBuilder#command(", FIRST),
            sink(Danger.COMMAND, "javax.script.ScriptEngine#eval(", FIRST),
            sink(Danger.COMMAND, "groovy.lang.GroovyShell#evaluate(", FIRST),
            sink(Danger.COMMAND, "org.springframework.expression.ExpressionParser#parseExpression(", FIRST),
            sink(Danger.REQUEST, "java.net.http.HttpRequest#newBuilder(java.net.URI", RECEIVER),
            sink(Danger.REQUEST, "java.net.http.HttpRequest.Builder#uri(", FIRST),
            sink(Danger.REQUEST, "java.net.URL#open", RECEIVER),
            sink(Danger.REQUEST, "org.springframework.web.client.RestTemplate#", FIRST),
            sink(Danger.REQUEST, "org.springframework.web.client.RestOperations#", FIRST),
            sink(Danger.REQUEST, "org.springframework.web.client.RestClient.UriSpec#uri(", FIRST),
            sink(Danger.REQUEST, "org.springframework.web.reactive.function.client.WebClient.UriSpec#uri(", FIRST),
            sink(Danger.REQUEST, "okhttp3.Request.Builder#url(", FIRST),
            sink(Danger.REQUEST, "org.jsoup.Jsoup#connect(", RECEIVER),
            sink(Danger.REDIRECT, "jakarta.servlet.http.HttpServletResponse#sendRedirect(", FIRST),
            sink(Danger.REDIRECT, "javax.servlet.http.HttpServletResponse#sendRedirect(", FIRST),
            sink(Danger.REDIRECT, "jakarta.ws.rs.core.Response#seeOther(", RECEIVER),
            sink(Danger.REDIRECT, "jakarta.ws.rs.core.Response#temporaryRedirect(", RECEIVER),
            sink(Danger.REDIRECT, "org.springframework.http.HttpHeaders#setLocation(", FIRST),
            sink(
                    Danger.REDIRECT,
                    "org.springframework.web.servlet.view.RedirectView#<init>(java.lang.String",
                    RECEIVER),
            sink(Danger.XML, "javax.xml.parsers.DocumentBuilder#parse(", FIRST),
            sink(Danger.XML, "javax.xml.parsers.SAXParser#parse(", FIRST),
            sink(Danger.XML, "javax.xml.stream.XMLInputFactory#createXML", FIRST),
            sink(Danger.XML, "javax.xml.transform.Transformer#transform(", FIRST),
            sink(Danger.XML, "org.dom4j.io.SAXReader#read(", FIRST),
            sink(Danger.XML, "org.jdom2.input.SAXBuilder#build(", FIRST),
            sink(Danger.XML, "org.xml.sax.XMLReader#parse(", FIRST),
            sink(Danger.OBJECT, "com.thoughtworks.xstream.XStream#fromXML(", FIRST),
            sink(Danger.OBJECT, "java.beans.XMLDecoder#<init>(", RECEIVER),
            sink(Danger.OBJECT, "java.io.ObjectInputStream#<init>(", RECEIVER),
            sink(Danger.OBJECT, "org.apache.commons.lang3.SerializationUtils#deserialize(", RECEIVER),
            sink(Danger.OBJECT, "org.springframework.util.SerializationUtils#deserialize(", RECEIVER));

    /// Calls that act on an argument, for every program.
    static List<Sink> sinks(Instruction call) {
        return SINKS.stream().filter(s -> call.symbol().startsWith(s.method())).toList();
    }

    /// Types whose values cannot carry an attack.
    private static final Set<String> HARMLESS = Set.of(
            "boolean",
            "byte",
            "char",
            "double",
            "float",
            "int",
            "long",
            "short",
            "void",
            "java.lang.Boolean",
            "java.lang.Double",
            "java.lang.Float",
            "java.lang.Integer",
            "java.lang.Long",
            "java.lang.Number",
            "java.lang.Short",
            "java.math.BigDecimal",
            "java.math.BigInteger",
            "java.util.Date",
            "java.util.Locale",
            "java.util.UUID");

    static boolean isHarmless(String type) {
        return HARMLESS.contains(type) || type.startsWith("java.time.");
    }

    /// Classes whose methods return something made of the object that they are called on.
    private static final List<String> CARRIERS = List.of(
            "java.lang.CharSequence#",
            "java.lang.Iterable#",
            "java.lang.Object#toString(",
            "java.lang.String#",
            "java.lang.StringBuffer#",
            "java.lang.StringBuilder#",
            "java.io.File#",
            "java.net.URI#",
            "java.net.URL#",
            "java.nio.file.Path#",
            "java.util.ArrayList#",
            "java.util.Collection#",
            "java.util.Iterator#",
            "java.util.LinkedHashMap#",
            "java.util.List#",
            "java.util.Map#",
            "java.util.Map.Entry#",
            "java.util.Optional#",
            "java.util.Set#",
            "java.util.stream.Stream#",
            "org.springframework.web.multipart.MultipartFile#getBytes(",
            "org.springframework.web.multipart.MultipartFile#getInputStream(");

    static boolean isCarrier(Instruction call) {
        return CARRIERS.stream().anyMatch(call.symbol()::startsWith);
    }

    /// Methods and constructors that return something made of their arguments.
    private static final List<String> MAKERS = List.of(
            "java.io.BufferedInputStream#<init>(",
            "java.io.BufferedReader#<init>(",
            "java.io.ByteArrayInputStream#<init>(",
            "java.io.File#<init>(",
            "java.io.InputStreamReader#<init>(",
            "java.io.StringReader#<init>(",
            "java.lang.String#<init>(",
            "java.lang.String#concat(",
            "java.lang.String#format",
            "java.lang.String#join(",
            "java.lang.String#replace",
            "java.lang.String#valueOf(",
            "java.lang.StringBuffer#",
            "java.lang.StringBuilder#",
            "java.net.URI#<init>(",
            "java.net.URI#create(",
            "java.net.URI#resolve(",
            "java.net.URL#<init>(",
            "java.net.URLDecoder#decode(",
            "java.nio.file.Path#of(",
            "java.nio.file.Path#resolve",
            "java.nio.file.Paths#get(",
            "java.util.ArrayList#<init>(",
            "java.util.Arrays#asList(",
            "java.util.Base64.Decoder#decode(",
            "java.util.List#copyOf(",
            "java.util.List#of(",
            "java.util.Map#of(",
            "java.util.Objects#requireNonNull",
            "java.util.Objects#toString(",
            "java.util.Optional#of",
            "java.util.Optional#orElse(",
            "java.util.Set#copyOf(",
            "java.util.Set#of(",
            "java.util.zip.GZIPInputStream#<init>(",
            "javax.xml.transform.stream.StreamSource#<init>(",
            "org.springframework.util.StringUtils#cleanPath(",
            "org.springframework.util.StringUtils#trim",
            "org.xml.sax.InputSource#<init>(");

    private static final String APACHE_STRINGS = "org.apache.commons.lang3.StringUtils#";

    static boolean isMaker(Instruction call) {
        return MAKERS.stream().anyMatch(call.symbol()::startsWith)
                || (call.symbol().startsWith(APACHE_STRINGS) && call.type().equals("java.lang.String"));
    }

    /// Methods that put their arguments into the object that they are called on.
    static boolean isFilling(Instruction call) {
        var name = call.name();
        return call.op() == Op.CALL
                && ((call.symbol().startsWith("java.lang.StringBu") && (name.equals("append") || name.equals("insert")))
                        || (call.symbol().startsWith("java.util.")
                                && (name.equals("add") || name.equals("addAll") || name.equals("addLast"))));
    }

    /// Only a parser makes something of the bytes of a file.
    private static final Set<Danger> ALL_BUT_CONTENT = EnumSet.complementOf(EnumSet.of(Danger.XML, Danger.OBJECT));

    /// What a method does away with, by the start of its key.
    private static final Map<String, Set<Danger>> CLEANERS = Map.of(
            "java.nio.file.Path#getFileName(", EnumSet.of(Danger.PATH),
            "java.io.File#getName(", EnumSet.of(Danger.PATH),
            "java.net.URLEncoder#encode(", EnumSet.allOf(Danger.class),
            "java.net.URI#getHost(", EnumSet.of(Danger.PATH, Danger.REQUEST, Danger.REDIRECT),
            "org.springframework.util.StringUtils#getFilename", EnumSet.of(Danger.PATH),
            "org.apache.commons.io.FilenameUtils#getName(", EnumSet.of(Danger.PATH),
            "org.apache.commons.io.FilenameUtils#getBaseName(", EnumSet.of(Danger.PATH),
            "org.springframework.web.multipart.MultipartFile#getBytes(", ALL_BUT_CONTENT,
            "org.springframework.web.multipart.MultipartFile#getInputStream(", ALL_BUT_CONTENT);

    static Set<Danger> cleaned(Instruction call) {
        for (var cleaner : CLEANERS.entrySet()) {
            if (call.symbol().startsWith(cleaner.getKey())) {
                return cleaner.getValue();
            }
        }
        return Set.of();
    }
}
