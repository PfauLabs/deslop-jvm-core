package io.pfaulabs.deslop.jvm.flow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import lombok.Builder;
import org.jspecify.annotations.Nullable;

/// A method, constructor, initializer or function literal with its code.
///
/// @param key unique in the program; a call names the method by it
/// @param enclosing the key of the method around a function literal or a local class
/// @param lock what a synchronized method locks: `this`, the name of the class, or an empty string
/// @param overrides the keys of all the methods that it overrides, in the program and in libraries
/// @param thrown the exceptions that it declares
/// @param self the register of `this`, or [Instruction#NONE] if the code does not use it
/// @param parameters the registers of the parameters; that of `this` comes first in an instance method
/// @param captured the registers for what the code takes from the method around it; a [Op#LAMBDA] gives their
/// values
/// @param code empty for an abstract or native method
@Builder
public record Method(
        String key,
        String owner,
        String name,
        @Nullable String enclosing,
        String file,
        boolean isStatic,
        boolean isConstructor,
        boolean isAbstract,
        boolean isFunction,
        String lock,
        String returnType,
        List<String> overrides,
        List<String> thrown,
        int self,
        List<Integer> parameters,
        List<Integer> captured,
        List<Local> locals,
        int registers,
        List<Instruction> code,
        List<Region> regions,
        int start,
        int end) {
    /// A register that has a name in the source.
    public record Local(int register, String name, String type) {}

    public Method {
        overrides = List.copyOf(overrides);
        thrown = List.copyOf(thrown);
        parameters = List.copyOf(parameters);
        captured = List.copyOf(captured);
        locals = List.copyOf(locals);
        code = List.copyOf(code);
        regions = List.copyOf(regions);
    }

    public boolean hasReceiver() {
        return !isStatic && !isFunction;
    }

    /// Whether the method can end without an exception once it has got to the instruction.
    public boolean canReturnFrom(int index) {
        var seen = new TreeSet<Integer>();
        var pending = new ArrayDeque<Integer>(List.of(index));
        while (!pending.isEmpty()) {
            int at = pending.remove();
            if (at >= code.size() || !seen.add(at)) {
                continue;
            }
            var i = code.get(at);
            if (i.op() == Op.RETURN) {
                return true;
            }
            if (i.fallsThrough()) {
                pending.add(at + 1);
            }
            if (i.target() != Instruction.NONE) {
                pending.add(i.target());
            }
        }
        return false;
    }

    /// The regions that an exception of an instruction may go to, up to the first one that lets none past.
    public List<Region> handlersAt(int index) {
        var found = new ArrayList<Region>();
        for (var region : regions) {
            if (region.covers(index)) {
                found.add(region);
                if (region.catchesAll()) {
                    break;
                }
            }
        }
        return found;
    }
}
