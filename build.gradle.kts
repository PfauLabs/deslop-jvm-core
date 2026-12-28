import com.vanniktech.maven.publish.JavaLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway

plugins {
    `java-library`
    alias(libs.plugins.lombok)
    alias(libs.plugins.errorprone)
    alias(libs.plugins.nullaway)
    alias(libs.plugins.spotless)
    alias(libs.plugins.maven.publish)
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
        target("src/*/java/**/*.java")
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
            "RedundantNullCheck",
            "DefaultLocale",
            "InterruptedExceptionSwallowed",
            "UnusedException",
            "ReturnsNullCollection",
            "ComparisonContractViolated",
            "TimeUnitMismatch",
            "EqualsBrokenForNull",
            "CheckedExceptionNotThrown",
            "RedundantThrows",
            "ConstantPatternCompile",
            "FieldCanBeLocal",
            "FieldCanBeStatic",
            "MethodCanBeStatic",
            "UnnecessaryBoxedVariable",
            "UnnecessaryBoxedAssignment",
            "UnnecessaryOptionalGet",
            "RedundantOverride",
            "UngroupedOverloads",
            "UnnecessarilyFullyQualified",
            "UnnecessaryDefaultInEnumSwitch",
            "YodaCondition",
            "InterfaceWithOnlyStatics",
            "TryWithResourcesVariable",
            "SystemExitOutsideMain",
            "Varifier",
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
    // The fonts are 4 MB of each archive on Maven Central, which limits the size of all releases in a month.
    // Older versions of javadoc neither add them nor know the option.
    if (javadocTool.get().metadata.languageVersion.asInt() >= 25) {
        (options as StandardJavadocDocletOptions).addBooleanOption("-no-fonts", true)
    }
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

mavenPublishing {
    configure(JavaLibrary(javadocJar = JavadocJar.Javadoc(), sourcesJar = SourcesJar.Sources()))
    publishToMavenCentral(automaticRelease = true)
    signAllPublications()

    coordinates(group.toString(), "deslop-jvm-core", version.toString())

    pom {
        name.set("deslop-jvm-core")
        description.set(
            "Zero-dependency JVM library models, TOML reader, bytecode reference scanner, " +
                "and external resource scanner shared by jakiri and kotachi."
        )
        inceptionYear.set("2026")
        url.set("https://github.com/PfauLabs/deslop-jvm-core")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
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
            url.set("https://github.com/PfauLabs/deslop-jvm-core")
            connection.set("scm:git:https://github.com/PfauLabs/deslop-jvm-core.git")
            developerConnection.set("scm:git:ssh://git@github.com/PfauLabs/deslop-jvm-core.git")
        }
    }
}

val hasSigningKey = providers.gradleProperty("signingInMemoryKey").isPresent
    || providers.gradleProperty("signing.keyId").isPresent

tasks.withType<Sign>().configureEach {
    onlyIf("signing credentials are provided or publishing to Maven Central") {
        hasSigningKey || gradle.taskGraph.allTasks.any { it.name.contains("MavenCentral") }
    }
}
