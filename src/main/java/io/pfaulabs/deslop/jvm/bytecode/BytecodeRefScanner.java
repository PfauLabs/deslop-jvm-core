package io.pfaulabs.deslop.jvm.bytecode;

import io.pfaulabs.deslop.jvm.bytecode.JvmClassFile.ConstantPool;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Zero-dependency scanner for compiled sibling JVM bytecode directories (Kotlin, Java, Groovy,
 * Scala). Streams each {@code .class} file to extract referenced types, cross-package types,
 * methods, fields, and supertypes/SAM-lambda implementors deterministically.
 */
@UtilityClass
public final class BytecodeRefScanner {
    private static final Set<String> IGNORED_SUPER_INTERNALS = Set.of(
            "java/lang/Object",
            "java/lang/Enum",
            "java/lang/Record"
    );

    /**
     * Aggregated bytecode reference scan output with deterministic sorted collections.
     *
     * @param types all referenced FQCNs
     * @param crossPackageTypes FQCNs referenced from a different package
     * @param methods referenced methods in {@code Owner#name(param1,param2)} format
     * @param fields referenced fields in {@code Owner#fieldName} format
     * @param implementorsBySuperFq map from supertype FQCN to implementing class or lambda markers
     * @param scannedOtherBytecode {@code true} if at least one valid {@code .class} file was parsed
     */
    public record ScanResult(
            Set<String> types,
            Set<String> crossPackageTypes,
            Set<String> methods,
            Set<String> fields,
            Map<String, Set<String>> implementorsBySuperFq,
            boolean scannedOtherBytecode
    ) {}

    /**
     * Scans all {@code .class} files recursively under {@code classDirs}. Non-existent directories
     * and malformed {@code .class} files are skipped safely.
     *
     * @param classDirs directories containing compiled {@code .class} files (may be {@code null} or empty)
     * @return immutable deterministic {@link ScanResult}
     */
    public static ScanResult scanDirs(Collection<Path> classDirs) {
        var acc = new Accumulator();
        if (classDirs == null || classDirs.isEmpty()) {
            return acc.toResult();
        }
        var sortedDirs = new TreeSet<Path>();
        for (var dir : classDirs) {
            if (dir != null) {
                sortedDirs.add(dir.toAbsolutePath().normalize());
            }
        }
        for (var dir : sortedDirs) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            final List<Path> classFiles;
            try (Stream<Path> walk = Files.walk(dir)) {
                classFiles = walk
                        .filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".class"))
                        .sorted()
                        .toList();
            } catch (IOException e) {
                throw new IllegalStateException(
                        "Cannot walk sibling classes directory " + dir + ": " + e.getMessage(), e);
            }
            for (var file : classFiles) {
                try {
                    JvmClassFile.parse(file).ifPresent(cf -> extractRefs(cf, acc));
                } catch (IOException e) {
                    throw new IllegalStateException(
                            "Cannot read sibling classfile " + file + ": " + e.getMessage(), e);
                }
            }
        }
        return acc.toResult();
    }

    private static void extractRefs(JvmClassFile cf, Accumulator acc) {
        var thisFq = JvmDescriptors.internalToFqName(cf.thisInternal());
        var thisPkg = JvmDescriptors.internalPackage(cf.thisInternal());
        acc.scannedCount++;

        if (cf.superInternal() != null && !IGNORED_SUPER_INTERNALS.contains(cf.superInternal())) {
            acc.recordImplementor(cf.superInternal(), thisFq, thisPkg);
        }
        for (var iface : cf.interfaces()) {
            acc.recordImplementor(iface, thisFq, thisPkg);
        }

        extractConstantPoolRefs(cf, thisFq, thisPkg, acc);

        for (var fieldDesc : cf.fieldDescriptors()) {
            acc.recordFieldDescriptor(fieldDesc, thisPkg);
        }
        for (var methodDesc : cf.methodDescriptors()) {
            var parsed = JvmDescriptors.parseMethodDescriptor(methodDesc);
            if (parsed != null) {
                acc.recordTypes(parsed.referencedInternals(), thisPkg);
            }
        }
    }

    private static void extractConstantPoolRefs(
            JvmClassFile cf,
            String thisFq,
            String thisPkg,
            Accumulator acc
    ) {
        var cp = cf.constantPool();
        var hasLambdaMetafactory = hasLambdaMetafactory(cp);
        for (var i = 1; i < cp.size(); i++) {
            switch (cp.tag(i)) {
                case ConstantPool.TAG_CLASS -> {
                    var internal = cp.className(i);
                    if (internal != null && !internal.equals(cf.thisInternal())) {
                        acc.recordType(internal, thisPkg);
                    }
                }
                case ConstantPool.TAG_FIELDREF -> {
                    var ref = cp.memberRef(i);
                    if (ref != null) {
                        acc.recordType(ref.ownerInternal(), thisPkg);
                        acc.fields.add(JvmDescriptors.internalToFqName(ref.ownerInternal()) + "#" + ref.name());
                        acc.recordFieldDescriptor(ref.descriptor(), thisPkg);
                    }
                }
                case ConstantPool.TAG_METHODREF, ConstantPool.TAG_INTERFACE_METHODREF -> {
                    var ref = cp.memberRef(i);
                    if (ref != null) {
                        acc.recordType(ref.ownerInternal(), thisPkg);
                        var parsed = JvmDescriptors.parseMethodDescriptor(ref.descriptor());
                        if (parsed != null) {
                            acc.recordTypes(parsed.referencedInternals(), thisPkg);
                            acc.methods.add(JvmDescriptors.internalToFqName(ref.ownerInternal())
                                    + "#" + ref.name() + "(" + parsed.paramsCsv() + ")");
                        }
                    }
                }
                case ConstantPool.TAG_INVOKE_DYNAMIC ->
                        recordInvokeDynamic(cp.dynamicNameAndType(i), hasLambdaMetafactory, thisFq, thisPkg, acc);
                case ConstantPool.TAG_DYNAMIC -> {
                    var nat = cp.dynamicNameAndType(i);
                    if (nat != null) {
                        acc.recordFieldDescriptor(nat.descriptor(), thisPkg);
                    }
                }
                default -> {
                }
            }
        }
    }

    private static boolean hasLambdaMetafactory(ConstantPool cp) {
        for (var i = 1; i < cp.size(); i++) {
            if (cp.tag(i) == ConstantPool.TAG_CLASS
                    && "java/lang/invoke/LambdaMetafactory".equals(cp.className(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNonLambdaDynamicName(String name) {
        // StringConcatFactory names and Groovy 4+ invokedynamic call-site prefixes (e.g. pogo:, mop:, indy:).
        return name.equals("makeConcatWithConstants")
                || name.equals("makeConcat")
                || name.indexOf(':') >= 0;
    }

    private static void recordInvokeDynamic(
            JvmClassFile.NameAndType nat,
            boolean hasLambdaMetafactory,
            String thisFq,
            String thisPkg,
            Accumulator acc
    ) {
        if (nat == null) {
            return;
        }
        var parsed = JvmDescriptors.parseMethodDescriptor(nat.descriptor());
        if (parsed == null) {
            return;
        }
        acc.recordTypes(parsed.referencedInternals(), thisPkg);
        var ret = parsed.returnInternal();
        if (hasLambdaMetafactory
                && ret != null
                && !isNonLambdaDynamicName(nat.name())
                && !"java/lang/String".equals(ret)
                && !IGNORED_SUPER_INTERNALS.contains(ret)) {
            acc.implementorsBySuperFq
                    .computeIfAbsent(JvmDescriptors.internalToFqName(ret), k -> new TreeSet<>())
                    .add("<bytecode-lambda>@" + thisFq);
        }
    }

    private static final class Accumulator {
        final Set<String> types = new TreeSet<>();
        final Set<String> crossPackageTypes = new TreeSet<>();
        final Set<String> methods = new TreeSet<>();
        final Set<String> fields = new TreeSet<>();
        final Map<String, Set<String>> implementorsBySuperFq = new TreeMap<>();
        int scannedCount;

        void recordType(String internal, String thisPkg) {
            var fq = JvmDescriptors.internalToFqName(internal);
            types.add(fq);
            if (!JvmDescriptors.internalPackage(internal).equals(thisPkg)) {
                crossPackageTypes.add(fq);
            }
        }

        void recordTypes(List<String> internals, String thisPkg) {
            for (var internal : internals) {
                recordType(internal, thisPkg);
            }
        }

        void recordFieldDescriptor(String desc, String thisPkg) {
            var internal = JvmDescriptors.parseFieldTypeInternal(desc);
            if (internal != null) {
                recordType(internal, thisPkg);
            }
        }

        void recordImplementor(String superInternal, String implFq, String thisPkg) {
            recordType(superInternal, thisPkg);
            implementorsBySuperFq
                    .computeIfAbsent(JvmDescriptors.internalToFqName(superInternal), k -> new TreeSet<>())
                    .add(implFq);
        }

        ScanResult toResult() {
            var frozenImpls = new TreeMap<String, Set<String>>();
            for (var e : implementorsBySuperFq.entrySet()) {
                frozenImpls.put(e.getKey(), Collections.unmodifiableSet(e.getValue()));
            }
            return new ScanResult(
                    Collections.unmodifiableSet(types),
                    Collections.unmodifiableSet(crossPackageTypes),
                    Collections.unmodifiableSet(methods),
                    Collections.unmodifiableSet(fields),
                    Collections.unmodifiableMap(frozenImpls),
                    scannedCount > 0
            );
        }
    }
}
