package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import io.pfaulabs.deslop.jvm.flow.Taint.Danger;
import io.pfaulabs.deslop.jvm.flow.Taint.Flow;
import io.pfaulabs.deslop.jvm.flow.Taint.Source;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class TaintTest {
    private static final String STRING = "java.lang.String";
    private static final String EXECUTE = "java.sql.Statement#executeQuery(java.lang.String)";
    private static final String REDIRECT = "jakarta.servlet.http.HttpServletResponse#sendRedirect(java.lang.String)";
    private static final String CONTAINS = "java.util.Set#contains(java.lang.Object)";

    private static List<Flow> flows(int register, Code... methods) {
        var program = Code.program(List.of(), methods);
        var source = new Source(methods[0].build(), register, Instruction.NONE, Set.of(Danger.values()), false);
        return new Taint(program, new Functions(program))
                .follow(List.of(source))
                .flows();
    }

    /// Puts a text into a statement and runs it.
    private static void query(Code code, int text) {
        var statement = code.put(Op.GET_FIELD, "demo.Main#statement", "java.sql.Statement", 0);
        var select = code.put(Op.CONSTANT, "select * from ", STRING);
        var joined = code.put(Op.BINARY, "+", STRING, select, text);
        code.put(Op.CALL, EXECUTE, "java.sql.ResultSet", statement, joined);
    }

    @Test
    void followsTheTextIntoAnotherMethod() {
        var main = new Code("demo.Main#main(java.lang.String)");
        var name = main.parameter(STRING);
        main.run(Op.CALL_EXACT, "demo.Main#find(java.lang.String)", "void", 0, name);
        main.run(Op.RETURN, NOTHING, NOTHING);
        var find = new Code("demo.Main#find(java.lang.String)");
        query(find, find.parameter(STRING));
        find.run(Op.RETURN, NOTHING, NOTHING);

        assertThat(flows(name, main, find)).singleElement().satisfies(flow -> {
            assertThat(flow.danger()).isEqualTo(Danger.SQL);
            assertThat(flow.method().name()).isEqualTo("find");
            assertThat(flow.through()).hasSize(1);
        });
    }

    @Test
    void stopsAtACheck() {
        var main = new Code("demo.Main#main(java.lang.String)");
        var name = main.parameter(STRING);
        var known = main.put(Op.GET_FIELD, "demo.Main#known", "java.util.Set", 0);
        main.put(Op.CALL, CONTAINS, "boolean", known, name);
        query(main, name);
        main.run(Op.RETURN, NOTHING, NOTHING);

        assertThat(flows(name, main)).isEmpty();
    }

    @Test
    void aNumberIsHarmless() {
        var main = new Code("demo.Main#main(java.lang.String)");
        var name = main.parameter(STRING);
        query(main, main.put(Op.CALL_STATIC, "java.lang.Integer#parseInt(java.lang.String)", "int", name));
        main.run(Op.RETURN, NOTHING, NOTHING);

        assertThat(flows(name, main)).isEmpty();
    }

    /// Sends the browser to `url` and returns.
    private static void redirect(Code code, int url) {
        var response = code.put(Op.GET_FIELD, "demo.Main#response", "jakarta.servlet.http.HttpServletResponse", 0);
        code.run(Op.CALL, REDIRECT, "void", response, url);
        code.run(Op.RETURN, NOTHING, NOTHING);
    }

    @Test
    void aTextThatIsOnlyAppendedDoesNotChooseTheServer() {
        var main = new Code("demo.Main#main(java.lang.String)");
        var page = main.parameter(STRING);
        var start = main.put(Op.CONSTANT, "https://example.com/", STRING);
        var url = main.put(Op.MOVE, NOTHING, STRING, start);
        var longer = main.put(Op.BINARY, "+", STRING, url, page);
        main.write(url, longer);
        redirect(main, url);

        assertThat(flows(page, main)).isEmpty();
    }

    @Test
    void followsTheAddressOfARedirect() {
        var main = new Code("demo.Main#main(java.lang.String)");
        var next = main.parameter(STRING);
        redirect(main, next);

        assertThat(flows(next, main)).extracting(Flow::danger).containsExactly(Danger.REDIRECT);
    }

    @Test
    void aComparedHostIsNoDanger() {
        var main = new Code("demo.Main#main(java.lang.String)");
        var next = main.parameter(STRING);
        var uri = main.put(Op.CALL_STATIC, "java.net.URI#create(java.lang.String)", "java.net.URI", next);
        var host = main.put(Op.CALL, "java.net.URI#getHost()", STRING, uri);
        var known = main.put(Op.CONSTANT, "example.com", STRING);
        main.put(Op.CALL, "java.lang.String#equals(java.lang.Object)", "boolean", known, host);
        redirect(main, next);

        assertThat(flows(next, main)).isEmpty();
    }

    /// Reads an upload with a parser and returns.
    private static List<Flow> parsed(String getter, String type) {
        var main = new Code("demo.Main#main(org.springframework.web.multipart.MultipartFile)");
        var file = main.parameter("org.springframework.web.multipart.MultipartFile");
        var content = main.put(Op.CALL, "org.springframework.web.multipart.MultipartFile#" + getter, type, file);
        var parser = main.put(Op.GET_FIELD, "demo.Main#parser", "javax.xml.parsers.DocumentBuilder", 0);
        main.put(
                Op.CALL,
                "javax.xml.parsers.DocumentBuilder#parse(java.io.InputStream)",
                "org.w3c.dom.Document",
                parser,
                content);
        main.run(Op.RETURN, NOTHING, NOTHING);
        return flows(file, main);
    }

    @Test
    void followsTheContentOfAnUploadIntoAParser() {
        assertThat(parsed("getInputStream()", "java.io.InputStream"))
                .extracting(Flow::danger)
                .containsExactly(Danger.XML);
        assertThat(parsed("getOriginalFilename()", STRING)).isEmpty();
    }
}
