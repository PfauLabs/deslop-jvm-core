package io.pfaulabs.deslop.jvm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.pfaulabs.deslop.jvm.model.ArtifactRule;
import io.pfaulabs.deslop.jvm.model.FqMatcher;
import io.pfaulabs.deslop.jvm.model.LibraryModels;
import io.pfaulabs.deslop.jvm.model.MetaAnnotationMode;
import io.pfaulabs.deslop.jvm.model.ModelException;
import io.pfaulabs.deslop.jvm.model.SemanticModels;
import io.pfaulabs.deslop.jvm.toml.TomlParseException;
import io.pfaulabs.deslop.jvm.toml.TomlReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class LibraryModelsTest {

    @Test
    void allBuiltinPacksLoadAndMatchIndexAndFilesystem() throws IOException {
        var repoRoot = Path.of(System.getProperty("deslop.repoRoot"));
        var modelsDir = repoRoot.resolve("src/main/resources/io/pfaulabs/deslop/jvm/models");
        var diskPackNames = new TreeSet<String>();
        try (var stream = Files.list(modelsDir)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".toml")).forEach(p -> {
                var fn = p.getFileName().toString();
                diskPackNames.add(fn.substring(0, fn.length() - ".toml".length()));
            });
        }
        assertThat(diskPackNames).hasSize(43);

        try (var in = LibraryModels.class.getResourceAsStream("/io/pfaulabs/deslop/jvm/models/index.txt")) {
            assertThat(in).isNotNull();
            var indexLines = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
            assertThat(indexLines).hasSize(43);
            assertThat(indexLines).isSorted();
        }

        var models = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);
        assertThat(models.activePackNames()).containsExactlyElementsOf(diskPackNames);
        assertThat(LibraryModels.builtinPackNames()).containsExactlyElementsOf(diskPackNames);
        assertThat(models.metaAnnotationMode()).isEqualTo(MetaAnnotationMode.ALL);
    }

    @Test
    void validatedJvmAndKotlinPresetsContainExpectedRules() {
        var models = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);

        // Compose @Composable is inert, NOT a root; @Preview stays a root
        assertThat(models.roots().entryAnnotations().matches("androidx.compose.runtime.Composable"))
                .isFalse();
        assertThat(models.roots().entryAnnotations().matches("androidx.compose.ui.tooling.preview.Preview"))
                .isTrue();
        assertThat(models.annotations().inertPackages().matches("androidx.compose.runtime.Composable"))
                .isTrue();

        // Kora ConfigMapper
        assertThat(models.config().annotations()).contains("io.koraframework.config.common.annotation.ConfigMapper");

        // Jakarta EE lifecycle annotations
        assertThat(models.annotations().lifecycleAnnotations().matches("jakarta.annotation.PostConstruct"))
                .isTrue();
        assertThat(models.annotations().lifecycleAnnotations().matches("javax.annotation.PostConstruct"))
                .isTrue();
        assertThat(models.annotations().lifecycleAnnotations().matches("jakarta.annotation.PreDestroy"))
                .isTrue();
        assertThat(models.annotations().lifecycleAnnotations().matches("javax.annotation.PreDestroy"))
                .isTrue();
        assertThat(models.annotations().lifecycleAnnotations().matches("jakarta.annotation.Resource"))
                .isTrue();
        assertThat(models.annotations().lifecycleAnnotations().matches("javax.annotation.Resource"))
                .isTrue();

        // Kotlin stdlib
        assertThat(models.roots().entryAnnotations().matches("kotlin.js.JsExport"))
                .isTrue();
        assertThat(models.roots().entryAnnotations().matches("kotlin.jvm.JvmStatic"))
                .isTrue();
        assertThat(models.roots().entryAnnotations().matches("kotlin.native.CName"))
                .isTrue();
        assertThat(models.semanticModels().blockingCalls()).contains("kotlin.io.FilesKt#*", "kotlin.io.path.PathsKt#*");
        assertThat(models.semanticModels().wallClocks())
                .contains(
                        "kotlin.time.Clock.System#now",
                        "kotlinx.datetime.Clock.System#now",
                        "kotlin.time.TimeSource.Monotonic#markNow",
                        "kotlin.time.TimeMark#elapsedNow",
                        "kotlin.system.TimingKt#measureTimeMillis",
                        "kotlin.system.TimingKt#measureNanoTime");
        assertThat(models.annotations().inertPackages().matches("kotlin.Suppress"))
                .isTrue();
        assertThat(models.annotations().inertPackages().matches("kotlinx.coroutines.ExperimentalCoroutinesApi"))
                .isTrue();
        assertThat(models.annotations().inertPackages().matches("org.jetbrains.annotations.NotNull"))
                .isTrue();

        // Kotlin coroutines
        assertThat(models.semanticModels().blockingCalls())
                .contains(
                        "kotlinx.coroutines.BuildersKt#runBlocking",
                        "kotlinx.coroutines.BuildersKt__BuildersKt#runBlocking");
        assertThat(models.semanticModels().sleepCalls()).contains("kotlinx.coroutines.DelayKt#delay");
        assertThat(models.semanticModels().blockingOffloadMethods()).contains("withContext", "runInterruptible");
        assertThat(models.semanticModels().blockingSchedulerMethods()).contains("flowOn");
        assertThat(models.semanticModels().blockingSchedulerTokens()).contains("Dispatchers.IO");

        // Kotlin serialization
        assertThat(models.reflection().serializerTypeAnnotations().matches("kotlinx.serialization.Serializable"))
                .isTrue();
        assertThat(models.annotations()
                        .inertAnnotations()
                        .matches("kotlinx.serialization.ExperimentalSerializationApi"))
                .isTrue();

        // Koin
        assertThat(models.roots().entryAnnotations().matches("org.koin.core.annotation.Module"))
                .isTrue();
        assertThat(models.roots().entryAnnotations().matches("org.koin.core.annotation.ComponentScan"))
                .isTrue();
        assertThat(models.roots().instantiatedAnnotations().matches("org.koin.core.annotation.Single"))
                .isTrue();
        assertThat(models.roots().instantiatedAnnotations().matches("org.koin.core.annotation.Factory"))
                .isTrue();
        assertThat(models.roots().instantiatedAnnotations().matches("org.koin.core.annotation.Scoped"))
                .isTrue();
        assertThat(models.roots().instantiatedAnnotations().matches("org.koin.core.annotation.KoinViewModel"))
                .isTrue();

        // Kotest + MockK
        assertThat(models.roots().entrySupertypes().matches("io.kotest.core.spec.style.FunSpec"))
                .isTrue();
        assertThat(models.test().mockAnnotations())
                .contains(
                        "io.mockk.impl.annotations.MockK",
                        "io.mockk.impl.annotations.RelaxedMockK",
                        "io.mockk.impl.annotations.SpyK",
                        "com.ninjasquad.springmockk.MockkBean",
                        "com.ninjasquad.springmockk.SpykBean");

        // Clikt & Ktor
        assertThat(models.roots().entrySupertypes().matches("com.github.ajalt.clikt.core.CliktCommand"))
                .isTrue();
        assertThat(models.roots().entrySupertypes().matches("com.github.ajalt.clikt.core.SuspendingCliktCommand"))
                .isTrue();
        assertThat(models.roots().entrySupertypes().matches("com.github.ajalt.clikt.core.CoreCliktCommand"))
                .isTrue();
        assertThat(models.roots().entrySupertypes().matches("io.ktor.server.application.Application"))
                .isTrue();

        // Spring, Resilience4j, Bukkit
        assertThat(models.roots()
                        .memberRefAttributes()
                        .get("io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker"))
                .contains("fallbackMethod");
        assertThat(models.roots().exprRefAttributes().get("org.springframework.security.access.prepost.PreAuthorize"))
                .contains("value");
        assertThat(models.roots().entrySupertypes().matches("org.bukkit.plugin.java.JavaPlugin"))
                .isTrue();
        assertThat(models.roots().bindingAnnotations().matches("org.bukkit.event.EventHandler"))
                .isTrue();

        // GraalVM SubstrateVM
        assertThat(models.roots().entryAnnotations().matches("com.oracle.svm.core.annotate.AutomaticFeature"))
                .isTrue();
        assertThat(models.roots().instantiatedAnnotations().matches("com.oracle.svm.core.annotate.TargetClass"))
                .isTrue();
        assertThat(models.roots().entryAnnotations().matches("com.oracle.svm.core.annotate.TargetClass"))
                .isFalse();
        assertThat(models.roots().entrySupertypes().matches("org.graalvm.nativeimage.hosted.Feature"))
                .isTrue();
        assertThat(models.roots().bindingAnnotations().matches("com.oracle.svm.core.annotate.Alias"))
                .isTrue();
        assertThat(models.roots().bindingAnnotations().matches("com.oracle.svm.core.annotate.Substitute"))
                .isTrue();
        assertThat(models.roots().bindingAnnotations().matches("com.oracle.svm.core.annotate.InjectAccessors"))
                .isTrue();

        // Netty async_handler_supertypes narrowed to ChannelHandler hierarchy
        assertThat(models.semanticModels().asyncHandlerSupertypes())
                .contains(
                        "io.netty.channel.ChannelHandler",
                        "io.netty.channel.ChannelInboundHandler",
                        "io.netty.channel.ChannelOutboundHandler",
                        "io.netty.channel.SimpleChannelInboundHandler")
                .doesNotContain("io.netty.channel.*");
    }

    @Test
    void hybridActivationMatchesArtifactsJarPrefixesAndFirebase() {
        var models = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);

        assertThat(models.hasReflectiveSerializer(
                        List.of("org.slf4j:slf4j-api:2.0.12"), List.of("slf4j-api-2.0.12.jar")))
                .isFalse();
        assertThat(models.hasDiContainer(List.of("org.slf4j:slf4j-api:2.0.12"), List.of("slf4j-api-2.0.12.jar")))
                .isFalse();

        assertThat(models.hasReflectiveSerializer(
                        List.of("com.fasterxml.jackson.core:jackson-databind:2.17.1"), List.of()))
                .isTrue();
        assertThat(models.hasReflectiveSerializer(List.of("org.springframework.data:spring-data-jpa:3.3.0"), List.of()))
                .isTrue();
        assertThat(models.hasReflectiveSerializer(List.of("com.google.firebase:firebase-firestore:25.0.0"), List.of()))
                .isTrue();
        assertThat(models.hasReflectiveSerializer(List.of(), List.of("firebase-database-21.0.0.jar")))
                .isTrue();
        assertThat(models.hasDiContainer(List.of("com.google.dagger:dagger:2.51"), List.of()))
                .isTrue();

        var rule = new ArtifactRule(Set.of("com.example:*", "org.foo:bar"), Set.of("MyLib-"), false);
        assertThat(rule.matches(List.of("com.example:anything:1.0"), List.of())).isTrue();
        assertThat(rule.matches(List.of("org.foo:bar"), List.of())).isTrue();
        assertThat(rule.matches(List.of("org.foo:baz:1.0"), List.of())).isFalse();
        assertThat(rule.matches(List.of(), List.of("mylib-2.0.jar"))).isTrue();
        assertThat(new ArtifactRule(Set.of(), Set.of(), true).matches(null, null))
                .isTrue();
    }

    @Test
    void disabledPacksCustomModelFilesGlobAndInlineOverridesWork(@TempDir Path tempDir) throws IOException {
        var modelsDir = tempDir.resolve("config/models");
        Files.createDirectories(modelsDir);
        Files.writeString(modelsDir.resolve("custom.toml"), """
                [roots]
                entry_supertypes = ["demo.CustomSpi"]

                [test]
                member_ref_annotations = ["demo.LegacyRef#target"]

                [annotations]
                inert_annotations = ["demo.InertMarker"]
                """);

        var models = LibraryModels.load(
                tempDir,
                Set.of("feign", "hibernate"),
                List.of("config/models/*.toml"),
                Map.of("reflection", Map.of("payload_param_annotations", List.of("demo.InlinePayload"))),
                Map.of("reflection.reflective_serializer", true),
                MetaAnnotationMode.PROJECT);

        assertThat(models.activePackNames()).doesNotContain("feign", "hibernate");
        assertThat(models.reflection().payloadParamAnnotations())
                .doesNotContain("feign.QueryMap")
                .contains("demo.InlinePayload");
        assertThat(models.roots().entrySupertypes().matches("demo.CustomSpi")).isTrue();
        // Legacy [test] member_ref_annotations folds into roots.memberRefAttributes
        assertThat(models.roots().memberRefAttributes().get("demo.LegacyRef")).containsExactly("target");
        assertThat(models.annotations().inertAnnotations().matches("demo.InertMarker"))
                .isTrue();
        assertThat(models.metaAnnotationMode()).isEqualTo(MetaAnnotationMode.PROJECT);
        // Inline unscoped reflective_serializer activates even with empty unit artifacts
        assertThat(models.hasReflectiveSerializer(List.of(), List.of())).isTrue();
    }

    @Test
    void validationErrorsThrowModelException(@TempDir Path tempDir) {
        assertThatThrownBy(() -> LibraryModels.resolveDisabledPacks(List.of("no-such-pack"), "test.toml"))
                .isInstanceOf(ModelException.class)
                .hasMessageContaining("unknown model pack");

        assertThatThrownBy(() -> LibraryModels.load(tempDir, null, List.of("missing.toml"), null, null, null))
                .isInstanceOf(ModelException.class)
                .hasMessageContaining("cannot read model file");

        assertThatThrownBy(() ->
                        LibraryModels.load(null, null, null, Map.of("bogus", Map.of("k", List.of("v"))), null, null))
                .isInstanceOf(ModelException.class)
                .hasMessageContaining("unknown model section");

        assertThatThrownBy(() -> MetaAnnotationMode.parse("bogus", "config"))
                .isInstanceOf(ModelException.class)
                .hasMessageContaining("unknown meta_annotations mode");

        assertThat(MetaAnnotationMode.parse(null, "config")).isEqualTo(MetaAnnotationMode.ALL);
        assertThat(MetaAnnotationMode.parse("OFF", "config")).isEqualTo(MetaAnnotationMode.OFF);
        assertThat(LibraryModels.isKnownModelSection("annotations")).isTrue();
        assertThat(LibraryModels.isKnownModelSection("roots")).isTrue();
        assertThat(LibraryModels.isKnownModelSection("reflection")).isTrue();
        assertThat(LibraryModels.isKnownModelSection(null)).isFalse();
        assertThat(LibraryModels.isKnownModelSection("nonexistent")).isFalse();
        assertThat(LibraryModels.isKnownListKey("annotations", "inert_packages"))
                .isTrue();
        assertThat(LibraryModels.isKnownBoolKey("reflection", "reflective_serializer"))
                .isTrue();
        assertThat(LibraryModels.isKnownBoolKey("reflection", "nope")).isFalse();
    }

    @Test
    void defaultLoadValueEqualityAndRecordsFreezeDefensively(@TempDir Path tempDir) throws IOException {
        var first = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);
        var second = LibraryModels.load(null, null, null, null, null, MetaAnnotationMode.ALL);
        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
        assertThat(first.toString()).contains("activePackNames=");

        var mutableSet = new LinkedHashSet<String>();
        mutableSet.add("demo.A");
        var testSection = new LibraryModels.TestSection(mutableSet);
        mutableSet.add("demo.Mutated");
        assertThat(testSection.mockAnnotations()).containsExactly("demo.A");
        assertThatThrownBy(() -> testSection.mockAnnotations().add("demo.X"))
                .isInstanceOf(UnsupportedOperationException.class);

        var semanticWithCopy = new SemanticModels(
                mutableSet, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
        assertThat(semanticWithCopy.blockingCalls()).containsExactly("demo.A", "demo.Mutated");

        // Absolute glob resolves cleanly; root-only glob fails fast
        var absDir = tempDir.resolve("abs-models");
        Files.createDirectories(absDir);
        Files.writeString(absDir.resolve("extra.toml"), """
                [roots]
                entry_supertypes = ["demo.AbsGlobSpi"]
                """);
        var fromAbsGlob =
                LibraryModels.load(null, null, List.of(absDir.toAbsolutePath() + "/*.toml"), null, null, null);
        assertThat(fromAbsGlob.roots().entrySupertypes().matches("demo.AbsGlobSpi"))
                .isTrue();

        assertThatThrownBy(() -> LibraryModels.load(null, null, List.of("/*.toml"), null, null, null))
                .isInstanceOf(ModelException.class)
                .hasMessageContaining("filesystem root");
    }

    @Test
    void artifactRuleSkipsEmptyEntriesAndMatchesWildcardsWithoutAllocatingUnnecessarily() {
        var emptyPrefixRule = new ArtifactRule(Set.of("", "com.example:*"), Set.of(""), false);
        assertThat(emptyPrefixRule.artifacts()).containsExactly("com.example:*");
        assertThat(emptyPrefixRule.jarPrefixes()).isEmpty();
        assertThat(emptyPrefixRule.matches(List.of(), List.of("anything-1.0.jar")))
                .isFalse();
        assertThat(emptyPrefixRule.matches(List.of("com.example:lib:1.0"), List.of()))
                .isTrue();
        assertThat(emptyPrefixRule.matches(List.of("com.example.sub:lib:1.0"), List.of()))
                .isFalse();
        assertThat(emptyPrefixRule.matches(List.of("no-colon"), List.of())).isFalse();
    }

    @Test
    void semanticModelsFingerprintIsDeterministicAndSensitiveToChanges() {
        var s1 = new LinkedHashSet<>(List.of("b#two", "a#one"));
        var s2 = new LinkedHashSet<>(List.of("a#one", "b#two"));
        var m1 = new SemanticModels(
                s1, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
        var m2 = new SemanticModels(
                s2, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
        var m3 = new SemanticModels(
                Set.of("a#one"),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of());

        assertThat(m1.fingerprint()).hasSize(64).isEqualTo(m2.fingerprint());
        assertThat(m1.fingerprint()).isNotEqualTo(m3.fingerprint());
        assertThat(SemanticModels.EMPTY.fingerprint()).hasSize(64);
    }

    @Test
    void fqMatcherHandlesExactWildcardsAndEmpty() {
        assertThat(FqMatcher.EMPTY.isEmpty()).isTrue();
        assertThat(FqMatcher.EMPTY.matches("a.B")).isFalse();

        var matcher = FqMatcher.compile(List.of("com.foo.Exact", "com.bar.*"));
        assertThat(matcher.isEmpty()).isFalse();
        assertThat(matcher.matches("com.foo.Exact")).isTrue();
        assertThat(matcher.matches("com.foo.Other")).isFalse();
        assertThat(matcher.matches("com.bar.Baz")).isTrue();
        assertThat(matcher.matches("")).isFalse();
        assertThat(matcher.matches(null)).isFalse();
    }

    @Test
    void tomlReaderParsesSubsetAndReportsParseErrors() {
        var entries = TomlReader.readEntries("""
                # top comment
                flag = true
                [section]
                label = "hello \\u0041 # not a comment" # trailing comment
                items = [
                    "one",
                    'two#keep',
                ]
                """, "sample.toml");
        assertThat(entries).hasSize(3);
        assertThat(TomlReader.parseBool(
                        entries.get(0).rawValue(), "sample.toml", entries.get(0).line()))
                .isTrue();
        assertThat(TomlReader.parseString(
                        entries.get(1).rawValue(), "sample.toml", entries.get(1).line()))
                .isEqualTo("hello A # not a comment");
        assertThat(TomlReader.parseStringList(
                        entries.get(2).rawValue(), "sample.toml", entries.get(2).line()))
                .containsExactly("one", "two#keep");
        assertThat(TomlReader.stripComment("a = \"x#y\" # z")).isEqualTo("a = \"x#y\" ");

        assertThatThrownBy(() -> TomlReader.readEntries("bad line without equals", "bad.toml"))
                .isInstanceOf(TomlParseException.class)
                .satisfies(e -> {
                    var tpe = (TomlParseException) e;
                    assertThat(tpe.source()).isEqualTo("bad.toml");
                    assertThat(tpe.line()).isEqualTo(1);
                });
        assertThatThrownBy(() -> TomlReader.parseBool("yes", "bad.toml", 4))
                .isInstanceOf(TomlParseException.class)
                .hasMessageContaining("bad.toml:4:");
        assertThatThrownBy(() -> TomlReader.parseString(null, "bad.toml", 5))
                .isInstanceOf(TomlParseException.class)
                .hasMessageContaining("bad.toml:5:");
        assertThatThrownBy(() -> TomlReader.parseStringList(null, "bad.toml", 6))
                .isInstanceOf(TomlParseException.class)
                .hasMessageContaining("bad.toml:6:");
        assertThatThrownBy(() -> TomlReader.readEntries("[a] [b]\nk = \"v\"", "bad.toml"))
                .isInstanceOf(TomlParseException.class)
                .hasMessageContaining("malformed TOML table header");
        assertThatThrownBy(() -> TomlReader.readEntries("items = [\n  \"one\",\n  \"two\"\n", "bad.toml"))
                .isInstanceOf(TomlParseException.class)
                .hasMessageContaining("unterminated array");
    }
}
