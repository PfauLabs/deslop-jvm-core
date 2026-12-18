package io.pfaulabs.deslop.jvm;

import static org.assertj.core.api.Assertions.assertThat;

import io.pfaulabs.deslop.jvm.model.LibraryModels;
import io.pfaulabs.deslop.jvm.model.MetaAnnotationMode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

final class DeterminismTest {
    private static Path repoRoot() {
        return Path.of(System.getProperty("deslop.repoRoot"));
    }

    @Test
    void noUnorderedHashCollectionsInMainSources() throws IOException {
        var mainDir = repoRoot().resolve("src/main/java");
        try (var walk = Files.walk(mainDir)) {
            var files =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            assertThat(files).isNotEmpty();
            for (var f : files) {
                var lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (var i = 0; i < lines.size(); i++) {
                    var line = lines.get(i);
                    if (line.contains("import java.util.HashMap;") || line.contains("import java.util.HashSet;")) {
                        assertThat(line)
                                .as("unordered collection in %s:%d", f, i + 1)
                                .contains("// determinism: lookup only");
                    }
                }
            }
        }
    }

    @Test
    void noCompilerOrToolSpecificImportsInMainSources() throws IOException {
        var mainDir = repoRoot().resolve("src/main/java");
        try (var walk = Files.walk(mainDir)) {
            var files =
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            assertThat(files).isNotEmpty();
            for (var f : files) {
                var text = Files.readString(f, StandardCharsets.UTF_8);
                assertThat(text)
                        .as("tool-neutral boundary in %s", f)
                        .doesNotContain("import com.sun.source.")
                        .doesNotContain("import javax.tools.")
                        .doesNotContain("import javax.lang.model.")
                        .doesNotContain("import org.gradle.");
            }
        }
    }

    @Test
    void everyMainPackageDeclaresNullMarkedPackageInfo() throws IOException {
        var mainDir = repoRoot().resolve("src/main/java");
        var pkgDirs = new TreeSet<Path>();
        try (var walk = Files.walk(mainDir)) {
            for (var f :
                    walk.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                var parent = f.getParent();
                if (parent != null) {
                    pkgDirs.add(parent);
                }
            }
        }
        assertThat(pkgDirs).isNotEmpty();
        for (var pkgDir : pkgDirs) {
            var pkgInfo = pkgDir.resolve("package-info.java");
            assertThat(pkgInfo)
                    .as("missing @NullMarked package-info.java in %s", pkgDir)
                    .isRegularFile();
            var text = Files.readString(pkgInfo, StandardCharsets.UTF_8);
            assertThat(text)
                    .as("@NullMarked annotation in %s", pkgInfo)
                    .contains("import org.jspecify.annotations.NullMarked;")
                    .contains("@NullMarked");
        }
    }

    @Test
    void libraryModelsLoadDeterministicallyAcrossInvocations() {
        var m1 = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);
        var m2 = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);

        assertThat(new ArrayList<>(m1.activePackNames())).isEqualTo(new ArrayList<>(m2.activePackNames()));
        assertThat(m1.semanticModels().fingerprint())
                .isEqualTo(m2.semanticModels().fingerprint());
        assertThat(new ArrayList<>(m1.reflection().payloadParamAnnotations()))
                .isEqualTo(new ArrayList<>(m2.reflection().payloadParamAnnotations()));
        assertThat(new ArrayList<>(m1.roots().entryAnnotations().exact()))
                .isEqualTo(new ArrayList<>(m2.roots().entryAnnotations().exact()));
        assertThat(m1.roots().entryAnnotations().prefixes())
                .isEqualTo(m2.roots().entryAnnotations().prefixes());
    }
}
