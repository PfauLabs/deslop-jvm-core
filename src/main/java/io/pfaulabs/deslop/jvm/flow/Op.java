package io.pfaulabs.deslop.jvm.flow;

/// What an [Instruction] does. `a`, `b` are its arguments and `to` the register it writes.
public enum Op {
    /// `to` = the literal `symbol` of the type `type`; the symbol of null is `null`.
    CONSTANT,
    /// `to = a`.
    MOVE,
    /// `to` = a value that the front end does not describe.
    UNKNOWN,
    /// `to = a.symbol`, or the static field `symbol` without an argument.
    GET_FIELD,
    /// `a.symbol = b`, or `symbol = a` for a static field.
    SET_FIELD,
    /// `to = a[b]`.
    GET_ELEMENT,
    /// `a[b] = c`.
    SET_ELEMENT,
    /// `to = a.length`.
    LENGTH,
    /// `to = new type(args)`, where `symbol` is the constructor.
    NEW,
    /// `to = new type[args]`; `detail` is the number of elements that an initializer lists.
    NEW_ARRAY,
    /// `to = a.symbol(b...)`, where the receiver decides which override runs; `detail` is its type.
    CALL,
    /// Like [#CALL], but exactly `symbol` runs: `super.m()`, `this(...)`.
    CALL_EXACT,
    /// `to = symbol(args)`.
    CALL_STATIC,
    /// `to` = the function `symbol`, a method with `captured` registers for the arguments.
    LAMBDA,
    /// `to` = a reference to the method `symbol`, bound to the object `a` if there is one.
    METHOD_REFERENCE,
    /// `to = symbol a`: `-`, `~`, `!`.
    UNARY,
    /// `to = a symbol b`; `detail` is the type in which the operands are compared or computed.
    BINARY,
    /// `to = a instanceof type`.
    IS_INSTANCE,
    /// `to = (type) a`.
    CAST,
    /// Goes on at `target`.
    JUMP,
    /// Goes on at `target` if `a` is true and at the next instruction if it is not.
    JUMP_IF,
    /// Leaves the method, with the value `a` if there is one.
    RETURN,
    /// Throws `a` of the static type `type`.
    THROW,
    /// The start of a handler: `to` = the exception caught.
    CATCH,
    /// Takes the lock of `a`.
    LOCK,
    /// Releases the lock of `a`.
    UNLOCK
}
