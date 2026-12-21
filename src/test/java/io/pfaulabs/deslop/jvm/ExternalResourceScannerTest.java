package io.pfaulabs.deslop.jvm;

import static org.assertj.core.api.Assertions.assertThat;

import io.pfaulabs.deslop.jvm.scan.ExternalResourceScanner;
import io.pfaulabs.deslop.jvm.scan.GraphqlSchemaScanner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ExternalResourceScannerTest {

    @Test
    void scansServicesSpringImportsPluginYmlGraphqlAndSiblingSources(@TempDir Path root) throws IOException {
        var resDir = root.resolve("resources");
        var servicesDir = resDir.resolve("META-INF/services");
        var springDir = resDir.resolve("META-INF/spring");
        var otherSrcDir = root.resolve("kotlin");
        Files.createDirectories(servicesDir);
        Files.createDirectories(springDir);
        Files.createDirectories(otherSrcDir);

        Files.writeString(servicesDir.resolve("com.example.Spi"), """
                # service provider
                com.example.impl.DefaultSpi
                com.example.impl.Outer$InnerSpi # inline comment
                """);
        Files.writeString(resDir.resolve("META-INF/spring.factories"), """
                org.springframework.context.ApplicationListener=com.example.boot.StartupListener
                """);
        Files.writeString(springDir.resolve("org.springframework.boot.autoconfigure.AutoConfiguration.imports"), """
                com.example.auto.MyAutoConfiguration
                """);
        Files.writeString(springDir.resolve("org.springframework.aot.hint.RuntimeHintsRegistrar.imports"), """
                com.example.aot.CustomHintsRegistrar
                """);
        Files.writeString(resDir.resolve("plugin.yml"), """
                name: Demo
                main: demo.DemoPlugin
                bootstrapper: demo.DemoBootstrapper
                """);
        Files.writeString(resDir.resolve("schema.graphqls"), """
                "User model"
                type User implements Node @entity(name: "users") {
                    id: ID!
                    "Display name"
                    displayName(locale: String = "en"): String!
                    # commentedField: String
                }
                extend type Query {
                    userById(id: ID!): User
                }
                input CreateUserInput {
                    email: String!
                }
                """);
        Files.writeString(otherSrcDir.resolve("Bridge.kt"), """
                package demo
                // commentedIdent com.example.CommentedOut
                /* blockCommentIdent
                   com.example.BlockCommented
                 */
                class Bridge {
                    fun run() {
                        val url = "https://example.com // keepInString"
                        val cls = "com.example.Reflected$Nested"
                        liveCall(url, cls)
                    }
                }
                """);

        var result = ExternalResourceScanner.scan(List.of(resDir), List.of(otherSrcDir));

        assertThat(result.serviceProviders())
                .contains(
                        "com.example.Spi",
                        "com.example.impl.DefaultSpi",
                        "com.example.impl.Outer.InnerSpi",
                        "com.example.boot.StartupListener",
                        "com.example.auto.MyAutoConfiguration",
                        "com.example.aot.CustomHintsRegistrar");
        assertThat(result.resourceFqNames())
                .contains(
                        "com.example.impl.DefaultSpi",
                        "com.example.impl.Outer.InnerSpi",
                        "com.example.boot.StartupListener",
                        "com.example.auto.MyAutoConfiguration",
                        "com.example.aot.CustomHintsRegistrar",
                        "demo.DemoPlugin",
                        "demo.DemoBootstrapper",
                        "com.example.Reflected.Nested")
                .doesNotContain("com.example.CommentedOut", "com.example.BlockCommented");
        assertThat(result.graphqlTypeFields().get("User")).containsExactly("displayName", "id");
        assertThat(result.graphqlTypeFields().get("Query")).containsExactly("userById");
        assertThat(result.graphqlTypeFields().get("CreateUserInput")).containsExactly("email");
        assertThat(result.otherLangIdentifiers())
                .contains("Bridge", "liveCall", "keepInString", "Reflected$Nested")
                .doesNotContain("commentedIdent", "blockCommentIdent");
    }

    @Test
    void helperScannersHandleEdgeCases() {
        var fqOut = new TreeSet<String>();
        ExternalResourceScanner.scanTextForFqNames("short", fqOut);
        ExternalResourceScanner.scanTextForFqNames("no.upper.case", fqOut);
        ExternalResourceScanner.scanTextForFqNames("load com.acme.pkg.Outer$Inner now", fqOut);
        assertThat(fqOut).containsExactly("com.acme.pkg.Outer.Inner");

        var idents = new TreeSet<String>();
        ExternalResourceScanner.scanSourceFileIdentifiers("""
                // skipLine
                /* skipBlock */
                val a = \"\"\"triple // insideTriple\"\"\"
                val b = 'x'
                """, idents);
        assertThat(idents)
                .contains("val", "a", "triple", "insideTriple", "b", "x")
                .doesNotContain("skipLine", "skipBlock");

        var gql = new TreeMap<String, Set<String>>();
        GraphqlSchemaScanner.scanContent("""
                \"\"\"
                type FakeInBlockString { fake: String }
                \"\"\"
                interface Named {
                    name: String!
                }
                """, gql);
        assertThat(gql).containsOnlyKeys("Named");
        assertThat(gql.get("Named")).containsExactly("name");
    }

    @Test
    void respectsConfiguredSiblingExtensionsInSharedSourceDir(@TempDir Path root) throws IOException {
        var sharedDir = root.resolve("src/main/java/demo");
        Files.createDirectories(sharedDir);
        Files.writeString(sharedDir.resolve("Leftover.java"), """
                package demo;
                final class Leftover {
                    static void deadMethod() {}
                }
                """);
        Files.writeString(sharedDir.resolve("Helper.kt"), """
                package demo
                fun kotlinEntry() = liveFromKotlin()
                """);

        var javaResult = ExternalResourceScanner.scan(
                List.of(), List.of(root.resolve("src/main/java")), ExternalResourceScanner.JAVA_SIBLING_EXTENSIONS);
        assertThat(javaResult.otherLangIdentifiers())
                .contains("kotlinEntry", "liveFromKotlin")
                .doesNotContain("Leftover", "deadMethod");

        var kotlinResult = ExternalResourceScanner.scan(
                List.of(), List.of(root.resolve("src/main/java")), ExternalResourceScanner.KOTLIN_SIBLING_EXTENSIONS);
        assertThat(kotlinResult.otherLangIdentifiers())
                .contains("Leftover", "deadMethod")
                .doesNotContain("kotlinEntry", "liveFromKotlin");

        // Uppercase extensions passed by callers are normalized once in scan()
        var upperExtResult =
                ExternalResourceScanner.scan(List.of(), List.of(root.resolve("src/main/java")), Set.of(".KT"));
        assertThat(upperExtResult.otherLangIdentifiers())
                .contains("kotlinEntry", "liveFromKotlin")
                .doesNotContain("Leftover");
    }

    @Test
    void graphqlScannerSkipsDirectiveParensWithKeywordTypes() {
        var gql = new TreeMap<String, Set<String>>();
        GraphqlSchemaScanner.scanContent("""
                directive @foo(arg: input, mode: type) on OBJECT | FIELD_DEFINITION
                "Description with \\"escaped\\" quote"
                \"\"\"
                Block string with escaped \\\"\"\" quotes
                type Fake { ignored: String }
                \"\"\"
                type Order @foo(arg: "x") {
                    id: ID!
                    total: Int!
                }
                """, gql);
        assertThat(gql).containsOnlyKeys("Order");
        assertThat(gql.get("Order")).containsExactly("id", "total");
    }

    @Test
    void scansGraalVmNativeImageJniReflectAndReachabilityMetadata(@TempDir Path root) throws IOException {
        var resDir = root.resolve("resources");
        var nativeDir = resDir.resolve("META-INF/native-image/io.example/demo");
        Files.createDirectories(nativeDir);

        Files.writeString(nativeDir.resolve("jni-config.json"), """
                [
                  {
                    "condition": {"typeReachable": "io.example.Native"},
                    "name": "[B"
                  },
                  {
                    "name": "io.example.Callback",
                    "methods": [
                      {"name": "findSessionTicket", "parameterTypes": ["byte[]"]},
                      {"name": "<init>", "parameterTypes": []}
                    ],
                    "fields": [{"name": "handle"}]
                  },
                  {
                    "name": "io.example.Outer$NativePacket",
                    "allDeclaredFields": true
                  }
                ]
                """);
        Files.writeString(nativeDir.resolve("reachability-metadata.json"), """
                {
                  "reflection": [
                    {
                      "type": "io.example.ReflectTarget",
                      "methods": [{"name": "invoke", "parameterTypes": []}]
                    }
                  ],
                  "jni": [
                    {
                      "type": {"name": "io.example.JniStruct"},
                      "allPublicFields": true
                    }
                  ]
                }
                """);

        var result = ExternalResourceScanner.scan(List.of(resDir), List.of());

        assertThat(result.resourceFqNames())
                .contains(
                        "io.example.Callback",
                        "io.example.Outer.NativePacket",
                        "io.example.ReflectTarget",
                        "io.example.JniStruct")
                .doesNotContain("[B");
        assertThat(result.nativeImageMembers().get("io.example.Callback"))
                .containsExactly("<init>", "findSessionTicket", "handle");
        assertThat(result.nativeImageMembers().get("io.example.ReflectTarget")).containsExactly("invoke");
        assertThat(result.nativeImageAllFieldsTypes())
                .containsExactly("io.example.JniStruct", "io.example.Outer.NativePacket");
    }
}
