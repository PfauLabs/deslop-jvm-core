package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class LocksTest {
    private static final String SUM = "demo.Account#sum";

    private static Code write(String key) {
        var code = new Code(key);
        code.run(Op.SET_FIELD, SUM, "int", 0, code.constant(0));
        code.run(Op.RETURN, NOTHING, NOTHING);
        return code;
    }

    private static Code call(String key, String callee) {
        var code = new Code(key);
        code.put(Op.CALL_EXACT, callee, "void", 0);
        code.run(Op.RETURN, NOTHING, NOTHING);
        return code;
    }

    private static Set<String> heldAtWrite(Code... methods) {
        var program = Code.program(List.of(), methods);
        var accesses = new Locks(program, new Functions(program)).accesses().getOrDefault(SUM, List.of());
        assertThat(accesses).hasSize(1);
        return accesses.get(0).held();
    }

    @Test
    void aMethodHoldsTheLocksOfAllItsCallers() {
        var set = "demo.Account#set()";
        assertThat(heldAtWrite(write(set), call("demo.Account#add()", set).locked()))
                .containsExactly("this");
        assertThat(heldAtWrite(write(set), call("demo.Account#add()", set).locked(), call("demo.Account#reset()", set)))
                .isEmpty();
    }

    @Test
    void aLockEndsWithItsBlock() {
        var code = new Code("demo.Account#set()");
        code.run(Op.LOCK, NOTHING, NOTHING, 0);
        code.run(Op.UNLOCK, NOTHING, NOTHING, 0);
        code.run(Op.SET_FIELD, SUM, "int", 0, code.constant(0));
        code.run(Op.RETURN, NOTHING, NOTHING);
        assertThat(heldAtWrite(code)).isEmpty();
    }

    @Test
    void findsLocksTakenInBothOrders() {
        var first = new Code("demo.A#one()").locked();
        first.put(Op.CALL_EXACT, "demo.B#two()", "void", 0);
        first.run(Op.RETURN, NOTHING, NOTHING);
        var second = new Code("demo.B#three()").locked();
        second.put(Op.CALL_EXACT, "demo.A#four()", "void", 0);
        second.run(Op.RETURN, NOTHING, NOTHING);
        var program = Code.program(
                List.of(), first, second, new Code("demo.B#two()").locked(), new Code("demo.A#four()").locked());

        var conflicts = new LockOrder(program, new Locks(program, new Functions(program))).conflicts();

        assertThat(conflicts).singleElement().satisfies(c -> {
            assertThat(c.first().held()).isEqualTo("demo.A");
            assertThat(c.first().taken()).isEqualTo("demo.B");
            assertThat(c.second().method().name()).isEqualTo("three");
        });
    }
}
