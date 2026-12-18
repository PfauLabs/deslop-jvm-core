package io.pfaulabs.deslop.jvm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import io.pfaulabs.deslop.jvm.bytecode.BytecodeRefScanner;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class BytecodeRefScannerTest {

    @Test
    void extractsTypesMethodsFieldsSubclassesAndLambdas(@TempDir Path root) throws IOException {
        var bridgeSrc = root.resolve("bridge-src");
        var bridgeOut = root.resolve("bridge-classes");
        var callerSrc = root.resolve("caller-src");
        var callerOut = root.resolve("caller-classes");
        Files.createDirectories(bridgeSrc.resolve("demo/bridge"));
        Files.createDirectories(bridgeOut);
        Files.createDirectories(callerSrc.resolve("demo/app"));
        Files.createDirectories(callerSrc.resolve("demo/bridge"));
        Files.createDirectories(callerOut);

        Files.writeString(bridgeSrc.resolve("demo/bridge/Notifier.java"), """
                package demo.bridge;
                @FunctionalInterface
                public interface Notifier {
                    void send(String message);
                }
                """);
        Files.writeString(bridgeSrc.resolve("demo/bridge/BaseService.java"), """
                package demo.bridge;
                public abstract class BaseService {
                    public int count;
                    public static class Nested {
                        public void work(int[] nums, String[][] grid) {}
                    }
                    public abstract void start();
                }
                """);
        Files.writeString(bridgeSrc.resolve("demo/bridge/ConsoleNotifier.java"), """
                package demo.bridge;
                public final class ConsoleNotifier implements Notifier {
                    public final String prefix;
                    public ConsoleNotifier(String prefix) { this.prefix = prefix; }
                    @Override
                    public void send(String message) {}
                }
                """);
        Files.writeString(bridgeSrc.resolve("demo/bridge/SamePkgTarget.java"), """
                package demo.bridge;
                public final class SamePkgTarget {
                    public static void ping() {}
                }
                """);

        compile(
                List.of(
                        bridgeSrc.resolve("demo/bridge/Notifier.java"),
                        bridgeSrc.resolve("demo/bridge/BaseService.java"),
                        bridgeSrc.resolve("demo/bridge/ConsoleNotifier.java"),
                        bridgeSrc.resolve("demo/bridge/SamePkgTarget.java")),
                List.of(),
                bridgeOut);

        Files.writeString(callerSrc.resolve("demo/app/AppCaller.java"), """
                package demo.app;
                import demo.bridge.BaseService;
                import demo.bridge.ConsoleNotifier;
                import demo.bridge.Notifier;
                public final class AppCaller extends BaseService implements Notifier {
                    private static final long LONG_CONST = 123456789012345L;
                    private static final double DOUBLE_CONST = 3.1415926535;
                    @Override
                    public void start() {}
                    @Override
                    public void send(String message) {}
                    public void run(Notifier n, String tag) {
                        n.send(tag + LONG_CONST + DOUBLE_CONST);
                        ConsoleNotifier c = new ConsoleNotifier("ok");
                        String p = c.prefix;
                        this.count = p.length();
                        new BaseService.Nested().work(new int[]{1}, new String[][]{{"a"}});
                        Notifier lambda = msg -> System.out.println(tag + msg);
                        lambda.send("hi");
                    }
                }
                """);
        Files.writeString(callerSrc.resolve("demo/bridge/SamePkgCaller.java"), """
                package demo.bridge;
                public final class SamePkgCaller {
                    public void call() {
                        SamePkgTarget.ping();
                    }
                }
                """);

        compile(
                List.of(
                        callerSrc.resolve("demo/app/AppCaller.java"),
                        callerSrc.resolve("demo/bridge/SamePkgCaller.java")),
                List.of(bridgeOut),
                callerOut);

        // Malformed classfile alongside valid ones must be skipped safely
        Files.write(callerOut.resolve("Corrupt.class"), new byte[] {0x01, 0x02, 0x03});

        var result = BytecodeRefScanner.scanDirs(List.of(callerOut));

        assertThat(result.scannedOtherBytecode()).isTrue();
        assertThat(result.types())
                .contains(
                        "demo.bridge.Notifier",
                        "demo.bridge.BaseService",
                        "demo.bridge.BaseService.Nested",
                        "demo.bridge.ConsoleNotifier",
                        "demo.bridge.SamePkgTarget");
        assertThat(result.crossPackageTypes())
                .contains(
                        "demo.bridge.Notifier",
                        "demo.bridge.BaseService",
                        "demo.bridge.BaseService.Nested",
                        "demo.bridge.ConsoleNotifier")
                .doesNotContain("demo.bridge.SamePkgTarget");
        assertThat(result.methods())
                .contains(
                        "demo.bridge.Notifier#send(java.lang.String)",
                        "demo.bridge.ConsoleNotifier#<init>(java.lang.String)",
                        "demo.bridge.BaseService.Nested#<init>()",
                        "demo.bridge.BaseService.Nested#work(int[],java.lang.String[][])",
                        "demo.bridge.SamePkgTarget#ping()");
        assertThat(result.fields()).contains("demo.bridge.ConsoleNotifier#prefix", "demo.app.AppCaller#count");
        assertThat(result.implementorsBySuperFq().get("demo.bridge.BaseService"))
                .contains("demo.app.AppCaller");
        assertThat(result.implementorsBySuperFq().get("demo.bridge.Notifier"))
                .contains("demo.app.AppCaller", "<bytecode-lambda>@demo.app.AppCaller");
        assertThat(result.implementorsBySuperFq()).doesNotContainKey("java.lang.String");
    }

    @Test
    void skipsGroovyPogoAndMopInvokedynamicCallSites(@TempDir Path dir) throws IOException {
        var bytes = buildSyntheticInvokeDynamicClass(
                "demo/GroovyCaller",
                List.of(
                        new String[] {"pogo:getProperty", "()Ldemo/GroovyTarget;"},
                        new String[] {"mop:invoke", "()Ldemo/MopTarget;"},
                        new String[] {"apply", "()Ldemo/RealSam;"}));
        Files.write(dir.resolve("GroovyCaller.class"), bytes);

        var result = BytecodeRefScanner.scanDirs(List.of(dir));
        assertThat(result.scannedOtherBytecode()).isTrue();
        assertThat(result.types()).contains("demo.GroovyTarget", "demo.MopTarget", "demo.RealSam");
        assertThat(result.implementorsBySuperFq()).doesNotContainKeys("demo.GroovyTarget", "demo.MopTarget");
        assertThat(result.implementorsBySuperFq().get("demo.RealSam"))
                .containsExactly("<bytecode-lambda>@demo.GroovyCaller");
    }

    @Test
    void returnsNotScannedWhenNoClassFilesExist(@TempDir Path emptyDir) {
        var result = BytecodeRefScanner.scanDirs(List.of(emptyDir, emptyDir.resolve("missing")));

        assertThat(result.scannedOtherBytecode()).isFalse();
        assertThat(result.types()).isEmpty();
        assertThat(result.methods()).isEmpty();
        assertThat(result.fields()).isEmpty();
        assertThat(result.implementorsBySuperFq()).isEmpty();
    }

    @Test
    void skipsClassfileWithTruncatedTwoSlotConstantPoolEntry(@TempDir Path dir) throws IOException {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            out.writeInt(0xCAFEBABE);
            out.writeShort(0);
            out.writeShort(61);
            out.writeShort(2); // count = 2, only slot 1 exists; TAG_LONG at slot 1 requires slot 2
            out.writeByte(5); // TAG_LONG
            out.writeLong(42L);
        }
        Files.write(dir.resolve("TruncatedLong.class"), buf.toByteArray());

        var result = BytecodeRefScanner.scanDirs(List.of(dir));
        assertThat(result.scannedOtherBytecode()).isFalse();
    }

    private static byte[] buildSyntheticInvokeDynamicClass(String thisInternal, List<String[]> indyEntries)
            throws IOException {
        var buf = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buf)) {
            // Constant pool layout:
            // 1: Utf8 thisInternal
            // 2: Class #1
            // 3: Utf8 "java/lang/Object"
            // 4: Class #3
            // 5: Utf8 "java/lang/invoke/LambdaMetafactory"
            // 6: Class #5
            // For each entry k (base = 7 + k * 4):
            //   base+0: Utf8 name
            //   base+1: Utf8 desc
            //   base+2: NameAndType #(base+0) #(base+1)
            //   base+3: InvokeDynamic #0 #(base+2)
            var cpCount = 7 + indyEntries.size() * 4;
            out.writeInt(0xCAFEBABE);
            out.writeShort(0);
            out.writeShort(61); // Java 17
            out.writeShort(cpCount);

            out.writeByte(1);
            out.writeUTF(thisInternal);
            out.writeByte(7);
            out.writeShort(1);

            out.writeByte(1);
            out.writeUTF("java/lang/Object");
            out.writeByte(7);
            out.writeShort(3);

            out.writeByte(1);
            out.writeUTF("java/lang/invoke/LambdaMetafactory");
            out.writeByte(7);
            out.writeShort(5);

            var idx = 7;
            for (var entry : indyEntries) {
                out.writeByte(1);
                out.writeUTF(entry[0]);
                out.writeByte(1);
                out.writeUTF(entry[1]);
                out.writeByte(12);
                out.writeShort(idx);
                out.writeShort(idx + 1);
                out.writeByte(18);
                out.writeShort(0);
                out.writeShort(idx + 2);
                idx += 4;
            }

            out.writeShort(0x0021); // public super
            out.writeShort(2); // this_class
            out.writeShort(4); // super_class
            out.writeShort(0); // interfaces_count
            out.writeShort(0); // fields_count
            out.writeShort(0); // methods_count
            out.writeShort(0); // attributes_count
        }
        return buf.toByteArray();
    }

    private static void compile(List<Path> sources, List<Path> classpath, Path outDir) throws IOException {
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).isNotNull();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        try (var fm = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            var units = fm.getJavaFileObjectsFromPaths(sources);
            var opts = new ArrayList<String>();
            opts.add("--release");
            opts.add("17");
            opts.add("-d");
            opts.add(outDir.toString());
            if (!classpath.isEmpty()) {
                opts.add("-classpath");
                opts.add(String.join(
                        File.pathSeparator,
                        classpath.stream().map(Path::toString).toList()));
            }
            var ok = compiler.getTask(null, fm, diagnostics, opts, null, units).call();
            assertThat(ok)
                    .as("javac diagnostics: %s", diagnostics.getDiagnostics())
                    .isTrue();
        }
    }
}
