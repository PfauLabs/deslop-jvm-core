# AGENTS.md — deslop-jvm-core Engineering Invariants

## Purpose

`deslop-jvm-core` (`io.pfaulabs:deslop-jvm-core`) is the shared zero-dependency Java 17 foundation consumed by both `jakiri` (Java 21) and `kotachi` (Kotlin / Java 17).

## Engineering Invariants

1. **Java 17 binary compatibility:** Always compile with `--release 17`, `-Xlint:all,-processing -Werror`. Never use JDK 18+ APIs or preview features.
2. **Zero runtime dependencies:** The published POM must have **zero** runtime dependencies. Lombok and JSpecify are `compileOnly` / `annotationProcessor` only; JUnit 5 and AssertJ are `testImplementation` only.
3. **Strict determinism:** Use `TreeMap`, `TreeSet`, and explicit sorting everywhere in `src/main/java`. `HashMap` and `HashSet` are forbidden unless annotated `// determinism: lookup only` on the import line. Enforced by `DeterminismTest`.
4. **Nullability & static analysis:** Every package under `src/main/java` must declare `package-info.java` annotated with `@NullMarked` (JSpecify) so bytecode exposes the non-null contract to `jakiri` (NullAway) and `kotachi` (`kotlinc`). Compilation enforces strict Error Prone + NullAway (`ERROR` mode, `jspecifyMode = true`) across main and test sources — never add `@SuppressWarnings("NullAway")`. Enforced by `DeterminismTest`. CI also runs JetBrains Qodana (`qodana-jvm-community`, `qodana.recommended` profile via `qodana.yaml`) with a zero-findings gate.
5. **Reproducible archives:** Preserve `isPreserveFileTimestamps = false`, `isReproducibleFileOrder = true`, and `exclude("**/.DS_Store")` on `ProcessResources`.
6. **Tool-neutral public API:** Never introduce dependencies on `javac` (`com.sun.source.*`, `javax.tools.*`, `javax.lang.model.*`), Kotlin Analysis API, or Gradle APIs.
7. **Declarative model packs:** Every `.toml` file under `src/main/resources/io/pfaulabs/deslop/jvm/models/` must declare `[library]` with `name`, contain at least one rule, and validate cleanly in `LibraryModelsTest`. `generateModelIndex` automatically builds `models/index.txt`.
8. **Code style:** Formatting is enforced by Spotless (`palantir-java-format`, 4 spaces, no wildcard imports) during `./gradlew check` — run `./gradlew spotlessApply` to auto-format. Doc comments are Markdown (`///`, JEP 467), never `/** */`; keep their lines under 115 characters, since the formatter breaks longer ones. Publish with JDK 25, whose `javadoc` sees them.

## Verification

```sh
./gradlew check jakiriCheck generatePomFileForMavenPublication generateMetadataFileForMavenPublication -PreleaseVersion=0.1.0
CI=true qodana scan --within-docker=true --print-problems --no-statistics
```
