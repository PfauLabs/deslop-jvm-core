package io.pfaulabs.deslop.jvm.flow;

import java.util.List;

/// One step of a method. Registers are numbered from zero, and every local variable has a register of its own.
///
/// @param to the register written, or [#NONE]
/// @param target the index of the instruction a jump goes to, or [#NONE]
/// @param isImplicit whether the code does not spell it out: the `close()` of a resource, the iterator of a loop
/// @param start the offset of the source it stands for in the file, or [#NONE]
public record Instruction(
        Op op,
        int to,
        List<Integer> args,
        String symbol,
        String type,
        String detail,
        int target,
        boolean isImplicit,
        int start,
        int end) {
    public static final int NONE = -1;

    public Instruction {
        args = List.copyOf(args);
    }

    public int arg(int index) {
        return args.get(index);
    }

    /// The register that a call gives for a parameter of the method it runs, or [#NONE].
    public int argumentFor(int parameter) {
        // The first parameter of a constructor is the new object, which is not an argument.
        var index = op == Op.NEW ? parameter - 1 : parameter;
        return index >= 0 && index < args.size() ? args.get(index) : NONE;
    }

    /// The bare name of the method that a call runs, or of the field: `add` for `java.util.List#add(E)`.
    public String name() {
        return Keys.name(symbol);
    }

    /// The type of the object that a call is made on, or else the one that declares the method.
    public String receiverType() {
        return detail.isEmpty() ? Keys.owner(symbol) : detail;
    }

    public boolean isCall() {
        return op == Op.CALL || op == Op.CALL_EXACT || op == Op.CALL_STATIC;
    }

    /// Whether the next instruction may run after this one.
    boolean fallsThrough() {
        return op != Op.JUMP && op != Op.RETURN && op != Op.THROW;
    }
}
