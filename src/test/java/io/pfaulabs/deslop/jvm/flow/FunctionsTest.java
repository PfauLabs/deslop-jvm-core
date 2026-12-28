package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// `plan(scheduling)` gives the function `Job#run()` to `scheduling`. Whether it runs at once depends on what its
/// callers pass.
final class FunctionsTest {
    private static final String ACCEPT = "java.util.function.Consumer#accept(T)";
    private static final String RUNNABLE_RUN = "java.lang.Runnable#run()";
    private static final String EXECUTE = "java.util.concurrent.Executor#execute(java.lang.Runnable)";
    private static final String PLAN = "demo.Job#plan(java.util.function.Consumer)";
    private static final String SCHEDULE = "demo.Job#schedule(java.lang.Runnable)";
    private static final String TASK = "demo.Job#run()";

    private static Code plan() {
        var plan = new Code(PLAN);
        var scheduling = plan.parameter("java.util.function.Consumer");
        plan.run(Op.CALL, ACCEPT, "void", scheduling, plan.put(Op.METHOD_REFERENCE, TASK, "java.lang.Runnable", 0));
        plan.run(Op.RETURN, NOTHING, NOTHING);
        return plan;
    }

    /// A caller of `plan` with a reference to a method, which belongs to an object if it is bound.
    private static Code passing(String key, String reference, boolean isBound) {
        var code = new Code(key).locked();
        var function = isBound
                ? code.put(Op.METHOD_REFERENCE, reference, "java.util.function.Consumer", 0)
                : code.put(Op.METHOD_REFERENCE, reference, "java.util.function.Consumer");
        code.run(Op.CALL_EXACT, PLAN, "void", 0, function);
        code.run(Op.RETURN, NOTHING, NOTHING);
        return code;
    }

    /// `schedule(command)`, which calls a method on the command or gives it to one.
    private static Code schedule(String called, boolean isOnCommand) {
        var code = new Code(SCHEDULE);
        var command = code.parameter("java.lang.Runnable");
        if (isOnCommand) {
            code.run(Op.CALL, called, "void", command);
        } else {
            code.run(Op.CALL, called, "void", 0, command);
        }
        code.run(Op.RETURN, NOTHING, NOTHING);
        return code;
    }

    private static List<String> startedByPlan(Code... others) {
        var all = new ArrayList<>(List.of(others));
        all.add(plan());
        all.add(Code.calling(TASK, "demo.Job#work()"));
        var program = Code.program(List.of(), all.toArray(new Code[0]));
        return program.methods().stream()
                .filter(m -> m.key().equals(PLAN))
                .flatMap(m -> new Functions(program).startedBy(m, m.code().get(1)).stream())
                .map(Method::key)
                .toList();
    }

    @Test
    void anExecutorRunsItLater() {
        assertThat(startedByPlan(passing("demo.Job#start()", EXECUTE, true))).isEmpty();
        assertThat(startedByPlan(passing("demo.Job#start()", SCHEDULE, true), schedule(EXECUTE, false)))
                .isEmpty();
    }

    @Test
    void aMethodThatCallsItRunsItAtOnce() {
        assertThat(startedByPlan(passing("demo.Job#start()", RUNNABLE_RUN, false)))
                .containsExactly(TASK);
        assertThat(startedByPlan(passing("demo.Job#start()", SCHEDULE, true), schedule(RUNNABLE_RUN, true)))
                .containsExactly(TASK);
    }

    @Test
    void oneCallerThatRunsItAtOnceIsEnough() {
        assertThat(startedByPlan(
                        passing("demo.Job#start()", EXECUTE, true), passing("demo.Job#now()", RUNNABLE_RUN, false)))
                .containsExactly(TASK);
    }

    @Test
    void nothingIsSaidAboutAFunctionFromOutside() {
        assertThat(startedByPlan()).isEmpty();
    }

    @Test
    void aFunctionInAFieldCountsAsWhatIsWrittenThere() {
        var way = "demo.Job#way";
        for (var isNow : List.of(true, false)) {
            var write = new Code("demo.Job#<init>()");
            var function = isNow
                    ? write.put(Op.METHOD_REFERENCE, RUNNABLE_RUN, "java.util.function.Consumer")
                    : write.put(Op.METHOD_REFERENCE, EXECUTE, "java.util.function.Consumer", 0);
            write.run(Op.SET_FIELD, way, "java.util.function.Consumer", 0, function);
            write.run(Op.RETURN, NOTHING, NOTHING);
            var start = new Code("demo.Job#start()");
            var read = start.put(Op.GET_FIELD, way, "java.util.function.Consumer", 0);
            start.run(Op.CALL_EXACT, PLAN, "void", 0, read);
            start.run(Op.RETURN, NOTHING, NOTHING);

            assertThat(startedByPlan(write, start)).isEqualTo(isNow ? List.of(TASK) : List.of());
        }
    }

    @Test
    void aQueueOnlyKeepsIt() {
        for (var isKept : List.of(true, false)) {
            var code = new Code("demo.Job#start()");
            var tasks = code.parameter("java.util.Queue");
            code.run(
                    Op.CALL,
                    isKept ? "java.util.Queue#add(E)" : "java.util.ArrayDeque#removeIf(java.util.function.Predicate)",
                    "void",
                    tasks,
                    code.put(Op.METHOD_REFERENCE, TASK, "java.lang.Runnable", 0));
            var program = Code.program(List.of(), code, Code.calling(TASK, "demo.Job#work()"));
            var start = program.methods().stream()
                    .filter(m -> m.name().equals("start"))
                    .findFirst()
                    .orElseThrow();
            assertThat(new Functions(program).startedBy(start, start.code().get(1)))
                    .extracting(Method::key)
                    .isEqualTo(isKept ? List.of() : List.of(TASK));
        }
    }

    @Test
    void aCircleOfCallsEnds() {
        var loop = new Code("demo.Job#loop(java.util.function.Consumer)");
        var scheduling = loop.parameter("java.util.function.Consumer");
        loop.run(Op.CALL_EXACT, "demo.Job#loop(java.util.function.Consumer)", "void", 0, scheduling);
        loop.run(Op.CALL_EXACT, PLAN, "void", 0, scheduling);
        loop.run(Op.RETURN, NOTHING, NOTHING);
        assertThat(startedByPlan(loop)).isEmpty();
    }

    @Test
    void onlyAFunctionThatRunsAtOnceHoldsTheLocksOfItsWriter() {
        for (var isNow : List.of(true, false)) {
            var program = Code.program(
                    List.of(),
                    plan(),
                    passing("demo.Job#start()", isNow ? RUNNABLE_RUN : EXECUTE, !isNow),
                    Code.calling(TASK, "demo.Job#work()"),
                    Code.calling("demo.Job#work()", "demo.Job#done()"));
            var locks = new Locks(program, new Functions(program));
            assertThat(program.methods())
                    .filteredOn(m -> m.key().equals(TASK))
                    .allSatisfy(m ->
                            assertThat(locks.heldAt(m, m.code().get(0))).isEqualTo(isNow ? Set.of("this") : Set.of()));
        }
    }
}
