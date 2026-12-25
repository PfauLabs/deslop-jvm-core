package io.pfaulabs.deslop.jvm.flow;

import io.pfaulabs.deslop.jvm.flow.FlowProgram.Caller;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap; // determinism: lookup only
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/// Methods that call each other in a circle on every way through them, so that none of them ever returns.
public final class Recursion {
    private final FlowProgram program;
    /// For each method that never returns, the call in it that does not come back.
    private final Map<String, Instruction> endless = new HashMap<>();

    public Recursion(FlowProgram program) {
        this.program = program;
        // Starts from the belief that no method returns and gives it up for each one that has a way out.
        for (var method : program.methods()) {
            for (var i : method.code()) {
                if (only(i) != null) {
                    endless.putIfAbsent(method.key(), i);
                }
            }
        }
        for (var isChanged = true; isChanged; ) {
            isChanged = false;
            for (var method : program.methods()) {
                if (endless.containsKey(method.key())) {
                    var call = callOnEveryWay(method);
                    if (call == null) {
                        endless.remove(method.key());
                        isChanged = true;
                    } else {
                        endless.put(method.key(), call);
                    }
                }
            }
        }
    }

    /// The calls that lead from a method back to a method that was there before, or an empty list if it may return.
    public List<Caller> circle(Method method) {
        var way = new ArrayList<Caller>();
        for (var at = method; at != null && way.stream().noneMatch(isIn(at)); ) {
            var call = endless.get(at.key());
            if (call == null) {
                return List.of();
            }
            way.add(new Caller(at, call));
            at = only(call);
        }
        return List.copyOf(way);
    }

    private static Predicate<Caller> isIn(Method method) {
        return caller -> caller.method().key().equals(method.key());
    }

    /// The one method that a call runs, whatever the objects are, or null.
    private @Nullable Method only(Instruction i) {
        if (!i.isCall()) {
            return null;
        }
        var targets = program.allTargets(i);
        return targets.size() == 1 ? targets.get(0) : null;
    }

    /// The first call that does not come back, or null if a way leads around all of them: to the end, or into a loop.
    private @Nullable Instruction callOnEveryWay(Method method) {
        var code = method.code();
        var state = new int[code.size()];
        Instruction found = null;
        // 1 while the ways from an instruction are being followed, 2 once they are done
        var pending = new ArrayDeque<Integer>();
        pending.push(0);
        while (!pending.isEmpty()) {
            int at = pending.peek();
            if (state[at] != 0) {
                state[at] = 2;
                pending.pop();
                continue;
            }
            state[at] = 1;
            var i = code.get(at);
            var target = only(i);
            if (target != null && endless.containsKey(target.key())) {
                found = found == null ? i : found;
                continue;
            }
            if (i.op() == Op.RETURN || i.op() == Op.THROW) {
                return null;
            }
            var next = new ArrayList<Integer>();
            if (i.fallsThrough()) {
                next.add(at + 1);
            }
            if (i.target() != Instruction.NONE) {
                next.add(i.target());
            }
            for (int to : next) {
                if (to >= code.size() || state[to] == 1) {
                    return null;
                }
                if (state[to] == 0) {
                    pending.push(to);
                }
            }
        }
        return found;
    }
}
