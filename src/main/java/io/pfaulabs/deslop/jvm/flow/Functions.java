package io.pfaulabs.deslop.jvm.flow;

import java.util.ArrayList;
import java.util.HashMap; // determinism: lookup only
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/// Which function literals and method references a register may hold, and which calls run them.
public final class Functions {
    private static final int MAX_MOVES = 5;
    private static final int MAX_FIELDS = 2;

    /// Methods of these packages that take a function run it before they return.
    private static final Set<String> RUNS_NOW = Set.of("java.util", "java.util.stream", "java.util.function");

    private static final Set<String> COLLECTS_ONLY = Set.of("java.util.Comparator", "java.util.stream.Collectors");

    /// Methods of functional interfaces that make a new function of two and run neither.
    private static final Set<String> COMBINES = Set.of("andThen", "compose", "and", "or", "negate");

    private final FlowProgram program;
    /// Where each field is written, for fields that hold a function.
    private final Map<String, List<Place>> fieldWrites = new HashMap<>();

    /// A register of a method.
    private record Place(Method method, int register) {}

    public Functions(FlowProgram program) {
        this.program = program;
        for (var method : program.methods()) {
            for (var instruction : method.code()) {
                if (instruction.op() == Op.SET_FIELD) {
                    var value = instruction.arg(instruction.args().size() - 1);
                    fieldWrites
                            .computeIfAbsent(instruction.symbol(), k -> new ArrayList<>())
                            .add(new Place(method, value));
                }
            }
        }
    }

    /// The methods of the program that run when something runs the object in a register.
    ///
    /// @param interfaceMethod what is called on it, such as `java.lang.Runnable#run()`
    public List<Method> codeOf(Method method, int register, String interfaceMethod) {
        var result = new LinkedHashSet<Method>();
        collectCode(method, register, interfaceMethod, result, 0);
        return List.copyOf(result);
    }

    private void collectCode(Method method, int register, String interfaceMethod, Set<Method> result, int depth) {
        if (method.hasReceiver()
                && !method.parameters().isEmpty()
                && register == method.parameters().get(0)) {
            result.addAll(implementation(method.owner(), interfaceMethod));
        }
        for (var origin : origins(method, register)) {
            switch (origin.op()) {
                case LAMBDA, METHOD_REFERENCE -> result.addAll(targets(origin));
                case NEW -> result.addAll(implementation(origin.type(), interfaceMethod));
                case GET_FIELD -> {
                    if (depth < MAX_FIELDS) {
                        for (var write : writesTo(origin.symbol())) {
                            collectCode(write.method(), write.register(), interfaceMethod, result, depth + 1);
                        }
                    }
                }
                default -> {
                    // Not known.
                }
            }
        }
    }

    /// The method that an object of the type runs, its own or that of the nearest superclass.
    private List<Method> implementation(String type, String interfaceMethod) {
        var candidates = program.overriders(interfaceMethod).stream()
                .filter(m -> !m.isAbstract() && program.isSubtype(type, m.owner()))
                .toList();
        return candidates.stream()
                .filter(m -> candidates.stream()
                        .noneMatch(o -> !o.owner().equals(m.owner()) && program.isSubtype(o.owner(), m.owner())))
                .toList();
    }

    /// What the program puts into a field.
    private List<Place> writesTo(String field) {
        return fieldWrites.getOrDefault(field, List.of());
    }

    /// Whether anything in the program writes the field, be it only with a parameter.
    public boolean isWritten(String field) {
        return fieldWrites.containsKey(field);
    }

    /// The instructions whose results the program puts into a field.
    public List<Instruction> writtenTo(String field) {
        return writesTo(field).stream()
                .flatMap(w -> origins(w.method(), w.register()).stream())
                .toList();
    }

    /// The code that a [Op#LAMBDA] or [Op#METHOD_REFERENCE] runs, as far as it is in the program.
    List<Method> targets(Instruction function) {
        var declared = program.method(function.symbol());
        if (function.op() == Op.LAMBDA) {
            return declared == null ? List.of() : List.of(declared);
        }
        var result = new ArrayList<Method>();
        if (declared != null && !declared.isAbstract()) {
            result.add(declared);
        } else {
            program.overriders(function.symbol()).stream()
                    .filter(m -> !m.isAbstract())
                    .forEach(result::add);
        }
        return result.size() > FlowProgram.MAX_TARGETS ? List.of() : List.copyOf(result);
    }

    /// The methods that an instruction runs: those that it calls, and the functions that it gives to a library to
    /// run at once.
    public List<Method> startedBy(Method method, Instruction i) {
        if (!i.isCall() && i.op() != Op.NEW) {
            return List.of();
        }
        var called = program.fewTargets(i);
        if (!called.isEmpty()) {
            return called;
        }
        return IntStream.range(0, i.args().size())
                .filter(a -> runsArgument(method, i, a))
                .boxed()
                .flatMap(a -> codeIn(method, i.arg(a)))
                .toList();
    }

    /// The methods behind the functions that a call gets as arguments.
    public List<Method> givenTo(Method method, Instruction call) {
        return call.args().stream().flatMap(a -> codeIn(method, a)).toList();
    }

    private Stream<Method> codeIn(Method method, int register) {
        return in(method, register).stream().flatMap(f -> targets(f).stream());
    }

    /// The functions that a register may hold, as far as the method itself says so.
    List<Instruction> in(Method method, int register) {
        return origins(method, register).stream()
                .filter(i -> i.op() == Op.LAMBDA || i.op() == Op.METHOD_REFERENCE)
                .toList();
    }

    /// The instructions whose results a register may hold, behind copies and casts.
    public List<Instruction> origins(Method method, int register) {
        var found = new ArrayList<Instruction>();
        follow(method, register, found);
        return found;
    }

    /// Adds the instructions behind copies and casts to `origins`. Returns the registers on the way, with the first.
    private static Set<Integer> follow(Method method, int register, List<Instruction> origins) {
        var seen = new TreeSet<Integer>();
        var registers = new TreeSet<Integer>(Set.of(register));
        for (var steps = 0; steps < MAX_MOVES && !registers.isEmpty(); steps++) {
            var next = new TreeSet<Integer>();
            for (var instruction : method.code()) {
                if (registers.contains(instruction.to())) {
                    if (isCopy(instruction)) {
                        next.add(instruction.arg(0));
                    } else {
                        origins.add(instruction);
                    }
                }
            }
            seen.addAll(registers);
            next.removeAll(seen);
            registers = next;
        }
        return seen;
    }

    /// The registers that may get the value of a register through copies and casts, and itself.
    private static Set<Integer> copiesOf(Method method, int register) {
        var found = new TreeSet<Integer>(Set.of(register));
        for (var size = 0; size < found.size(); ) {
            size = found.size();
            method.code().stream()
                    .filter(i -> isCopy(i) && found.contains(i.arg(0)))
                    .forEach(i -> found.add(i.to()));
        }
        return found;
    }

    private static boolean isCopy(Instruction i) {
        return i.op() == Op.MOVE || i.op() == Op.CAST;
    }

    /// Whether the instruction calls the method of a functional interface that is not in the program.
    boolean isInvocation(Instruction call) {
        return call.op() == Op.CALL && isFunctionType(Keys.owner(call.symbol()));
    }

    private static boolean isFunctionType(String type) {
        return type.startsWith("java.util.function.")
                || type.equals("java.lang.Runnable")
                || type.equals("java.util.concurrent.Callable");
    }

    /// Whether the key is that of a method that runs a function, such as `java.util.function.Consumer#accept(T)`.
    private static boolean isFunctionMethod(String key) {
        return isFunctionType(Keys.owner(key)) && !COMBINES.contains(Keys.name(key));
    }

    /// Whether a call that leaves the program runs the function in one of its arguments before it returns.
    boolean runsArgument(Method method, Instruction call, int argument) {
        if (call.op() != Op.CALL || !isFunctionMethod(call.symbol())) {
            return runsItsArguments(call);
        }
        return argument == 0 || new HandedOver().isRunBy(method, call, argument);
    }

    /// Whether a library method runs the functions it is given before it returns. One that hands them on to another
    /// function does not say so, see [#runsArgument], and `tasks.add(() -> run())` only keeps them.
    boolean runsItsArguments(Instruction call) {
        var owner = Keys.owner(call.symbol());
        var member = Keys.member(call.symbol());
        if (!member.contains("java.util.function.") && !member.contains("java.util.Comparator")) {
            return false;
        }
        var dot = owner.lastIndexOf('.');
        if (dot > 0 && RUNS_NOW.contains(owner.substring(0, dot))) {
            return !COLLECTS_ONLY.contains(owner) && !isFunctionMethod(call.symbol());
        }
        return owner.equals("java.lang.Iterable") || owner.startsWith("java.util.concurrent.Concurrent");
    }

    /// What becomes of a function that is given to another function, as in `scheduling.accept(() -> run())`. If
    /// `scheduling` is `Runnable::run`, it runs at once. If it is `executor::execute`, another thread runs it.
    ///
    /// Looks for one way on which it runs at once. What it does not know does not run it. An object answers one
    /// question.
    private final class HandedOver {
        /// Enough for code that people write, and it keeps the search short in a large program.
        private static final int MAX_PLACES = 100;

        /// The registers seen, those of functions with the argument that they get.
        private final Set<String> seen = new TreeSet<>();

        /// Whether a call runs the function in one of its arguments before it returns.
        ///
        /// @param call a call of the method of a functional interface
        /// @param argument its number, which is not 0, since that is the function called
        boolean isRunBy(Method method, Instruction call, int argument) {
            return runs(method, call.arg(0), call.symbol(), argument);
        }

        /// Whether the function in a register runs its argument with this number. The first one is 1, as in a call.
        private boolean runs(Method method, int function, String called, int argument) {
            if (!isNew(method, function, " " + argument)) {
                return false;
            }
            var origins = new ArrayList<Instruction>();
            var registers = follow(method, function, origins);
            return registers.stream()
                            .anyMatch(r -> givenAs(method, r).stream()
                                    .anyMatch(g -> runs(g.method(), g.register(), called, argument)))
                    || origins.stream().anyMatch(o -> switch (o.op()) {
                        case LAMBDA -> targets(o).stream().anyMatch(t -> runsParameter(t, argument - 1));
                        case METHOD_REFERENCE -> referenceRuns(method, o, argument);
                        case NEW -> implementation(o.type(), called).stream().anyMatch(t -> runsParameter(t, argument));
                        case GET_FIELD ->
                            writesTo(o.symbol()).stream()
                                    .anyMatch(w -> runs(w.method(), w.register(), called, argument));
                        default -> false;
                    });
        }

        private boolean referenceRuns(Method method, Instruction reference, int argument) {
            var isBound = !reference.args().isEmpty();
            // `Runnable::run` runs what it is given, and `other::accept` gives it to the other function.
            if (isFunctionCall(reference.symbol())
                    && (isBound ? runs(method, reference.arg(0), reference.symbol(), argument) : argument == 1)) {
                return true;
            }
            if (isFunctionMethod(reference.symbol())) {
                // Any class may implement an interface of the JDK, so that those in the program say nothing.
                return false;
            }
            var targets = targets(reference);
            return targets.isEmpty()
                    ? runsItsArguments(reference)
                    : targets.stream()
                            .anyMatch(t -> runsParameter(t, isBound || t.isConstructor() ? argument : argument - 1));
        }

        private boolean runsParameter(Method method, int parameter) {
            return parameter < method.parameters().size()
                    && isRunIn(method, method.parameters().get(parameter));
        }

        /// Whether the method runs the function in a register before it returns.
        private boolean isRunIn(Method method, int register) {
            if (!isNew(method, register, "")) {
                return false;
            }
            var registers = copiesOf(method, register);
            for (var i : method.code()) {
                for (var position = 0; position < i.args().size(); position++) {
                    if (registers.contains(i.arg(position)) && isRunAt(method, i, position)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean isRunAt(Method method, Instruction i, int position) {
            if (i.op() == Op.LAMBDA) {
                // `() -> command.run()` runs the command if something runs it.
                return targets(i).stream()
                                .anyMatch(t -> position < t.captured().size()
                                        && isRunIn(t, t.captured().get(position)))
                        && isRunIn(method, i.to());
            }
            if (i.op() == Op.METHOD_REFERENCE) {
                return isFunctionCall(i.symbol()) && isRunIn(method, i.to());
            }
            if (!i.isCall()) {
                return false;
            }
            if (i.op() == Op.CALL && isFunctionCall(i.symbol()) && (position == 0 || isRunBy(method, i, position))) {
                return true;
            }
            return runsItsArguments(i) || program.fewTargets(i).stream().anyMatch(t -> runsParameter(t, position));
        }

        /// Whether a call of the method on a function runs the function.
        private boolean isFunctionCall(String key) {
            var declared = program.method(key);
            return declared == null ? isFunctionMethod(key) : declared.isAbstract();
        }

        /// The registers that hold what a parameter or a captured variable gets, in the methods that give it.
        private List<Place> givenAs(Method method, int register) {
            var result = new ArrayList<Place>();
            var parameter = method.parameters().indexOf(register);
            if (parameter >= 0) {
                for (var caller : program.callers(method)) {
                    var argument = caller.call().argumentFor(parameter);
                    if (argument != Instruction.NONE) {
                        result.add(new Place(caller.method(), argument));
                    }
                }
            }
            var captured = method.captured().indexOf(register);
            var around = captured < 0 || method.enclosing() == null ? null : program.method(method.enclosing());
            if (around != null) {
                around.code().stream()
                        .filter(i -> i.op() == Op.LAMBDA && i.symbol().equals(method.key()))
                        .forEach(i -> result.add(new Place(around, i.arg(captured))));
            }
            return result;
        }

        private boolean isNew(Method method, int register, String argument) {
            return seen.size() < MAX_PLACES && seen.add(method.key() + " " + register + argument);
        }
    }
}
