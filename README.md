# deslop-jvm-core

Zero-dependency Java 17 core library shared by [jakiri](https://github.com/PfauLabs/jakiri) (Java) and [kotachi](https://github.com/PfauLabs/kotachi) (Kotlin).

## What It Provides

- **`io.pfaulabs.deslop.jvm.toml`**: Strict, dependency-free TOML subset parser (`TomlReader`, `TomlParseException`).
- **`io.pfaulabs.deslop.jvm.model`**: Declarative JVM & Kotlin framework model loader (`LibraryModels`, `SemanticModels`, `FqMatcher`, `ArtifactRule`, `MetaAnnotationMode`, `ModelException`) with 42 bundled `.toml` ecosystem packs and hybrid artifact/JAR activation.
- **`io.pfaulabs.deslop.jvm.bytecode`**: Zero-dependency streaming `.class` file scanner (`BytecodeRefScanner`) extracting types, cross-package types, methods, fields, supertypes, and SAM-lambda implementors.
- **`io.pfaulabs.deslop.jvm.flow`**: Language-neutral code model (`CodeUnit`, `Method`, `Instruction`) that a front end fills in, and what follows from it across methods: call targets (`FlowProgram`), values and ranges (`Summaries`, `Values`), escaping exceptions (`Exceptions`), locks (`Locks`, `LockOrder`), side effects (`Effects`), unclosed resources (`Resources`), text from outside (`Taint`), calls to databases and other servers (`Remote`), loops over collections (`Loop`) and endless recursion (`Recursion`).
- **`io.pfaulabs.deslop.jvm.scan`**: External resource, `META-INF/services`, Spring `spring.factories` / `*.imports`, GraphQL SDL (`GraphqlSchemaScanner`), and comment-aware sibling-source identifier scanner (`ExternalResourceScanner`).

## Usage (Gradle)

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("io.pfaulabs:deslop-jvm-core:0.3.1")
}
```

## Build & Verification

```sh
./gradlew check jakiriCheck
./gradlew publishToMavenLocal -PreleaseVersion=0.3.1
```

## License

MIT — see [LICENSE](LICENSE).
