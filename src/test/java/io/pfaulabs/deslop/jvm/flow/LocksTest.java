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

    private static Set<String> heldAtWrite(Code... methods) {
        var program = Code.program(List.of(), methods);
        var accesses = new Locks(program, new Functions(program)).accesses().getOrDefault(SUM, List.of());
        assertThat(accesses).hasSize(1);
        return accesses.get(0).held();
    }

    @Test
    void aMethodHoldsTheLocksOfAllItsCallers() {
        var set = "demo.Account#set()";
        assertThat(heldAtWrite(
                        write(set), Code.calling("demo.Account#add()", set).locked()))
                .containsExactly("this");
        assertThat(heldAtWrite(
                        write(set),
                        Code.calling("demo.Account#add()", set).locked(),
                        Code.calling("demo.Account#reset()", set)))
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
        var first = Code.calling("demo.A#one()", "demo.B#two()").locked();
        var second = Code.calling("demo.B#three()", "demo.A#four()").locked();
        var program = Code.program(
                List.of(), first, second, new Code("demo.B#two()").locked(), new Code("demo.A#four()").locked());

        var conflicts = new LockOrder(program, new Locks(program, new Functions(program))).conflicts();

        assertThat(conflicts).singleElement().satisfies(c -> {
            assertThat(c.first().held()).isEqualTo("demo.A");
            assertThat(c.first().taken()).isEqualTo("demo.B");
            assertThat(c.second().method().name()).isEqualTo("three");
        });
    }

    @Test
    void knowsWhatIsHeldAtACall() {
        var locked = Code.calling("demo.Account#add()", "demo.Bank#ask()").locked();
        var free = Code.calling("demo.Account#read()", "demo.Bank#ask()");
        var program = Code.program(List.of(), locked, free);
        var locks = new Locks(program, new Functions(program));

        assertThat(program.methods())
                .extracting(m -> locks.heldAt(m, m.code().get(0)))
                .containsExactly(Set.of("this"), Set.of());
    }
}
