package io.pfaulabs.deslop.jvm.flow;

import java.util.ArrayList;
import java.util.List;

/// Writes the methods that a front end would make of a source file.
final class Code {
    static final String NOTHING = "";

    private final List<Integer> parameters = new ArrayList<>();
    private final List<Method.Local> locals = new ArrayList<>();
    private final List<Instruction> code = new ArrayList<>();
    private final List<Region> regions = new ArrayList<>();
    private final Method.MethodBuilder builder;
    private int registers;

    /// An instance method, whose object is in register 0.
    Code(String key) {
        this(key, false);
    }

    Code(String key, boolean isStatic) {
        var name = Keys.name(key);
        builder = Method.builder()
                .key(key)
                .owner(Keys.owner(key))
                .name(name)
                .file("Demo.java")
                .isStatic(isStatic)
                .isConstructor(name.equals("<init>"))
                .lock(NOTHING)
                .returnType("void")
                .overrides(List.of())
                .thrown(List.of())
                .self(isStatic ? Instruction.NONE : 0)
                .captured(List.of());
        if (!isStatic) {
            parameter("demo.Self");
        }
    }

    /// A method that only calls another one.
    static Code calling(String key, String called) {
        var code = new Code(key);
        code.put(Op.CALL_EXACT, called, "void", 0);
        code.run(Op.RETURN, NOTHING, NOTHING);
        return code;
    }

    int parameter(String type) {
        parameters.add(registers);
        locals.add(new Method.Local(registers, "p" + registers, type));
        return registers++;
    }

    Code locked() {
        builder.lock("this");
        return this;
    }

    /// The index of the next instruction.
    int here() {
        return code.size();
    }

    int put(Op op, String symbol, String type, Integer... args) {
        add(op, registers, symbol, type, Instruction.NONE, args);
        return registers++;
    }

    /// Puts what one register holds into another one that has a value already.
    void write(int to, int from) {
        add(Op.MOVE, to, NOTHING, NOTHING, Instruction.NONE, from);
    }

    void run(Op op, String symbol, String type, Integer... args) {
        add(op, Instruction.NONE, symbol, type, Instruction.NONE, args);
    }

    void jump(Op op, int target, Integer... args) {
        add(op, Instruction.NONE, NOTHING, NOTHING, target, args);
    }

    int constant(int value) {
        return put(Op.CONSTANT, Integer.toString(value), "int");
    }

    void region(int from, int to, int handler, String... types) {
        regions.add(new Region(from, to, handler, List.of(types)));
    }

    private void add(Op op, int to, String symbol, String type, int target, Integer... args) {
        var at = code.size();
        code.add(new Instruction(op, to, List.of(args), symbol, type, NOTHING, target, false, at, at + 1));
    }

    Method build() {
        return builder.parameters(parameters)
                .locals(locals)
                .registers(registers)
                .code(code)
                .regions(regions)
                .start(0)
                .end(code.size())
                .build();
    }

    static FlowProgram program(List<LibraryMethod> library, Code... methods) {
        var built = List.of(methods).stream().map(Code::build).toList();
        var types = new ArrayList<TypeInfo>();
        types.add(new TypeInfo("java.io.IOException", List.of("java.lang.Exception"), false, NOTHING));
        built.stream()
                .map(Method::owner)
                .distinct()
                .forEach(owner -> types.add(new TypeInfo(owner, List.of("java.lang.Object"), false, "Demo.java")));
        var unit = new CodeUnit(built, types, List.of(), library);
        return FlowProgram.of(List.of(unit), key -> false);
    }
}
