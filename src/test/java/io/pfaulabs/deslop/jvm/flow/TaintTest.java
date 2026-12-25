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
}
