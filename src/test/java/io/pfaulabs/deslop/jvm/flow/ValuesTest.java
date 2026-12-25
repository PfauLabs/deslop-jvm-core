package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

final class ValuesTest {
    private static Map<Integer, Truth> conditions(Code code, Code... others) {
        var all = new Code[others.length + 1];
        all[0] = code;
        System.arraycopy(others, 0, all, 1, others.length);
        var truths = new TreeMap<Integer, Truth>();
        new Summaries(Code.program(List.of(), all)).valuesOf(code.build()).forEach((index, i, state) -> {
            if (i.op() == Op.JUMP_IF) {
                truths.put(index, state.get(i.arg(0)).truth());
            }
        });
        return truths;
    }

    @Test
    void aBranchTeachesTheCodeBehindIt() {
        var code = new Code("demo.Main#run(int)");
        var n = code.parameter("int");
        code.jump(Op.JUMP_IF, 6, code.put(Op.BINARY, ">", "boolean", n, code.constant(3)));
        code.jump(Op.JUMP_IF, 6, code.put(Op.BINARY, "<", "boolean", n, code.constant(9)));
        code.run(Op.RETURN, NOTHING, NOTHING);

        assertThat(conditions(code)).containsExactly(Map.entry(2, Truth.UNKNOWN), Map.entry(5, Truth.YES));
    }

    @Test
    void knowsWhatAMethodReturns() {
        var zero = new Code("demo.Main#zero()", true);
        zero.run(Op.RETURN, NOTHING, NOTHING, zero.constant(0));
        var code = new Code("demo.Main#run()", true);
        var result = code.put(Op.CALL_STATIC, "demo.Main#zero()", "int");
        code.jump(Op.JUMP_IF, 4, code.put(Op.BINARY, "!=", "boolean", result, code.constant(0)));
        code.run(Op.RETURN, NOTHING, NOTHING);

        assertThat(conditions(code, zero)).containsValue(Truth.NO);
    }
}
