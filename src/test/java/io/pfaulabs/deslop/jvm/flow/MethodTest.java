package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class MethodTest {
    @Test
    void onlySomeWaysEndWithoutAnException() {
        var code = new Code("demo.Main#main()");
        var isDone = code.put(Op.CALL_EXACT, "demo.Main#isDone()", "boolean", 0);
        code.jump(Op.JUMP_IF, 4, isDone);
        var failure = code.put(Op.NEW, "java.lang.Error#<init>()", "java.lang.Error");
        code.run(Op.THROW, NOTHING, "java.lang.Error", failure);
        code.run(Op.RETURN, NOTHING, NOTHING);
        var method = code.build();

        assertThat(method.canReturnFrom(0)).isTrue();
        assertThat(method.canReturnFrom(2)).isFalse();
        assertThat(method.canReturnFrom(4)).isTrue();
    }

    @Test
    void aLoopWithoutAnEndNeverReturns() {
        var code = new Code("demo.Main#main()");
        code.jump(Op.JUMP, 0);

        assertThat(code.build().canReturnFrom(0)).isFalse();
    }
}
