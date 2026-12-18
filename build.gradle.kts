import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway

plugins {
    `java-library`
    `maven-publish`
    alias(libs.plugins.lombok)
    alias(libs.plugins.errorprone)
    alias(libs.plugins.nullaway)
    alias(libs.plugins.spotless)
}

group = "io.pfaulabs"
version = providers.gradleProperty("releaseVersion").orElse("0.1.0-SNAPSHOT").get()

repositories {
    mavenCentral()
}

lombok {
    version.set(libs.versions.lombok.asProvider())
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
    withJavadocJar()
}

dependencies {
    compileOnly(libs.jspecify)
    testCompileOnly(libs.jspecify)
    errorprone(libs.errorprone.core)
    errorprone(libs.nullaway)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testRuntimeOnly(libs.junit.launcher)
}

nullaway {
    annotatedPackages.add("io.pfaulabs.deslop")
    jspecifyMode.set(true)
}

spotless {
    java {
        target("src/**/*.java")
        palantirJavaFormat().style("PALANTIR").formatJavadoc(false)
        removeUnusedImports()
        forbidWildcardImports()
        formatAnnotations()
        trimTrailingWhitespace()
        endWithNewline()
    }
}

val generateModelIndex = tasks.register("generateModelIndex") {
    val modelsDir = layout.projectDirectory.dir("src/main/resources/io/pfaulabs/deslop/jvm/models")
    val outDir = layout.buildDirectory.dir("generated-resources/models")
    inputs.dir(modelsDir).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(outDir)
    doLast {
        val names = modelsDir.asFile.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".toml") }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()
        val indexFile = outDir.get().file("io/pfaulabs/deslop/jvm/models/index.txt").asFile
        indexFile.parentFile.mkdirs()
        indexFile.writeText(names.joinToString("\n") + if (names.isNotEmpty()) "\n" else "")
    }
}

sourceSets.named("main") {
    resources.srcDir(generateModelIndex)
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(
        listOf(
            "-Xlint:all,-processing",
            "-Werror",
            "-XDaddTypeAnnotationsToSymbol=true",
        )
    )
    options.errorprone {
        allErrorsAsWarnings.set(false)
        error(
            "DefaultCharset",
            "MissingOverride",
            "ClassCanBeStatic",
            "EqualsUnsafeCast",
            "ImmutableEnumChecker",
            "JdkObsolete",
            "MixedMutabilityReturnType",
            "MutablePublicArray",
            "OperatorPrecedence",
            "ReferenceEquality",
            "ReturnValueIgnored",
            "StringSplitter",
            "UnnecessaryAnonymousClass",
            "UnusedMethod",
            "UnusedVariable",
            "EmptyCatch",
            "FallThrough",
            "MissingCasesInEnumSwitch",
            "IntLongMath",
            "NarrowingCompoundAssignment",
            "InconsistentOverloads",
            "CatchAndPrintStackTrace",
            "WildcardImport",
            "MultipleTopLevelClasses",
            "UnnecessaryParentheses",
            "FieldCanBeFinal",
            "ClassInitializationDeadlock",
        )
        nullaway {
            error()
            checkOptionalEmptiness.set(true)
            checkContracts.set(true)
            handleTestAssertionLibraries.set(true)
            acknowledgeRestrictiveAnnotations.set(true)
            treatGeneratedAsUnannotated.set(true)
        }
    }
}

tasks.named<Javadoc>("javadoc") {
    options.encoding = "UTF-8"
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}

val testJavaVersion = providers.gradleProperty("testJavaVersion").map(String::toInt)

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    if (testJavaVersion.isPresent) {
        javaLauncher.set(javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(testJavaVersion.get()))
        })
    }
    systemProperty("deslop.repoRoot", projectDir.absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

tasks.withType<ProcessResources>().configureEach {
    exclude("**/.DS_Store")
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.named("check") {
    dependsOn(tasks.named("javadoc"))
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
            pom {
                name.set("deslop-jvm-core")
                description.set(
                    "Zero-dependency JVM library models, TOML reader, bytecode reference scanner, " +
                        "and external resource scanner shared by jakiri and kotachi."
                )
                url.set("https://github.com/PfauLabs/deslop-jvm-core")
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }
                developers {
                    developer {
                        id.set("pfaulabs")
                        name.set("Pfau Labs")
                        url.set("https://github.com/PfauLabs")
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/PfauLabs/deslop-jvm-core.git")
                    developerConnection.set("scm:git:ssh://git@github.com/PfauLabs/deslop-jvm-core.git")
                    url.set("https://github.com/PfauLabs/deslop-jvm-core")
                }
            }
        }
    }
    repositories {
        maven {
            name = "pages"
            url = uri(
                providers.gradleProperty("pagesRepoDir")
                    .orElse(layout.buildDirectory.dir("maven-repo").map { it.asFile.absolutePath })
                    .get()
            )
        }
    }
}
