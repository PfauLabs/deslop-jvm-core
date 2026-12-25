package io.pfaulabs.deslop.jvm.flow;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/// A loop over the elements of a collection.
///
/// @param collection the register of what the loop goes over
/// @param element the register that the next element comes into
/// @param from the index of the first instruction of the body
/// @param to the index behind the last one
public record Loop(int collection, int element, int from, int to) {
    private static final String ITERATOR = "java.lang.Iterable#iterator()";
    private static final String NEXT = "java.util.Iterator#next()";

    /// The for-each loops of a method.
    public static List<Loop> in(Method method) {
        var code = method.code();
        var loops = new ArrayList<Loop>();
        for (var at = 0; at < code.size(); at++) {
            var next = code.get(at);
            if (!next.isImplicit() || !next.symbol().equals(NEXT)) {
                continue;
            }
            var end = at;
            for (var index = at + 1; index < code.size(); index++) {
                var target = code.get(index).target();
                if (target != Instruction.NONE && target <= at) {
                    end = index;
                }
            }
            for (var iterator : code) {
                if (iterator.isImplicit() && iterator.symbol().equals(ITERATOR) && iterator.start() == next.start()) {
                    loops.add(new Loop(iterator.arg(0), next.to(), at + 1, end));
                }
            }
        }
        return loops;
    }

    /// Whether a register holds the same as another one, maybe under the name of a variable.
    public static boolean isSame(Method method, int register, int other) {
        return register == other
                || method.code().stream().anyMatch(i -> i.op() == Op.MOVE && i.to() == register && i.arg(0) == other);
    }

    /// The registers whose values depend on the element at hand.
    public TreeSet<Integer> dependents(Method method) {
        return dependents(method, element, from, to);
    }

    /// The registers in a part of a method whose values are made of the one in `register`.
    public static TreeSet<Integer> dependents(Method method, int register, int from, int to) {
        var found = new TreeSet<Integer>();
        found.add(register);
        for (var isChanged = true; isChanged; ) {
            isChanged = false;
            for (var i : method.code().subList(from, to)) {
                if (i.to() != Instruction.NONE && i.args().stream().anyMatch(found::contains)) {
                    isChanged |= found.add(i.to());
                }
            }
        }
        return found;
    }
}
