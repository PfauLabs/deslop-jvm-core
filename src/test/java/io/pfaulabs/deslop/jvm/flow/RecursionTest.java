package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

final class RecursionTest {
    private static List<FlowProgram.Caller> circle(Code... methods) {
        return new Recursion(Code.program(List.of(), methods)).circle(methods[0].build());
    }

    @Test
    void findsACircleOfTwoMethods() {
        var ping = Code.calling("demo.Main#ping()", "demo.Main#pong()");
        var pong = Code.calling("demo.Main#pong()", "demo.Main#ping()");

        assertThat(circle(ping, pong)).extracting(step -> step.method().name()).containsExactly("ping", "pong");
    }

    @Test
    void aWayAroundTheCallEndsIt() {
        var code = new Code("demo.Main#walk(boolean)");
        var isDone = code.parameter("boolean");
        code.jump(Op.JUMP_IF, 2, isDone);
        code.run(Op.CALL_EXACT, "demo.Main#walk(boolean)", "void", 0, isDone);
        code.run(Op.RETURN, NOTHING, NOTHING);

        assertThat(circle(code)).isEmpty();
    }

    @Test
    void aServerThatLoopsForeverIsNoRecursion() {
        var code = new Code("demo.Main#serve()");
        code.jump(Op.JUMP, 0);
        var other = Code.calling("demo.Main#start()", "demo.Main#serve()");

        assertThat(circle(other, code)).isEmpty();
    }
}
