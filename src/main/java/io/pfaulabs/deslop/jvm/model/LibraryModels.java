package io.pfaulabs.deslop.jvm.model;

import io.pfaulabs.deslop.jvm.toml.TomlReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.PatternSyntaxException;
import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Declarative JVM library and framework models loaded from built-in {@code models/*.toml} presets,
 * user-supplied model files, and inline model overrides.
 *
 * <p>Uses hybrid activation:
 * <ul>
 *   <li>Exact FQCN rules (annotations, supertypes, blocking calls, etc.) from every enabled preset
 *       are always active so fat-JARs, shaded starters, and custom BOMs continue to work.</li>
 *   <li>Unit-wide flags ({@code reflective_serializer}, {@code di_container}) activate only on
 *       units whose resolved dependency coordinates or classpath JARs match the pack's
 *       {@code [library]} matcher (or always when declared in an unscoped project-local model).</li>
 * </ul>
 */
@Getter
@Accessors(fluent = true)
public final class LibraryModels {
    private static final String MODELS_RESOURCE_PREFIX = "/io/pfaulabs/deslop/jvm/models/";
    private static final String INDEX_RESOURCE = MODELS_RESOURCE_PREFIX + "index.txt";
    private static final Set<String> SKIPPED_WALK_DIRS = Set.of(".git", "build", ".gradle", "node_modules");

    private static final Map<String, Set<String>> KNOWN_LIST_KEYS = Map.of(
            "roots", Set.of(
                    "entry_annotations", "instantiated_annotations", "binding_annotations",
                    "entry_supertypes", "member_ref_attributes", "expr_ref_attributes"
            ),
            "reflection", Set.of(
                    "payload_param_annotations", "instantiated_supertypes",
                    "serializer_type_annotations", "proxy_type_annotations"
            ),
            "config", Set.of(
                    "annotations", "field_annotations", "named_component_annotations",
                    "property_ref_annotations"
            ),
            "boilerplate", Set.of(
                    "entity_annotations", "bean_annotations", "field_di_annotations", "resource_types"
            ),
            "async", Set.of(
                    "blocking_calls", "non_blocking_calls", "reactive_types",
                    "async_callback_owners", "async_handler_supertypes",
                    "offload_methods", "scheduler_methods", "blocking_schedulers"
            ),
            "time_in_test", Set.of("clocks", "sleep"),
            "test", Set.of("mock_annotations", "member_ref_annotations"),
            "annotations", Set.of("inert_packages", "inert_annotations", "lifecycle_annotations")
    );

    private static final Map<String, Set<String>> KNOWN_BOOL_KEYS = Map.of(
            "roots", Set.of("di_container"),
            "reflection", Set.of("reflective_serializer")
    );

    private static volatile Map<String, ParsedPack> cachedBuiltinPacks;

    /**
     * Entry-point and framework root model rules.
     *
     * @param entryAnnotations annotations marking framework-invoked entry points
     * @param instantiatedAnnotations annotations marking framework-instantiated components
     * @param bindingAnnotations annotations marking framework-bound members
     * @param entrySupertypes supertypes marking framework-invoked implementations
     * @param memberRefAttributes annotation FQCN to attribute names holding member references
     * @param exprRefAttributes annotation FQCN to attribute names holding expression references
     * @param diContainerRules artifact rules activating naming-DI container awareness
     */
    public record Roots(
            FqMatcher entryAnnotations,
            FqMatcher instantiatedAnnotations,
            FqMatcher bindingAnnotations,
            FqMatcher entrySupertypes,
            Map<String, Set<String>> memberRefAttributes,
            Map<String, Set<String>> exprRefAttributes,
            List<ArtifactRule> diContainerRules
    ) {}

    /**
     * Reflective serialization and proxy model rules.
     *
     * @param payloadParamAnnotations parameter annotations whose types are serialized reflectively
     * @param instantiatedSupertypes supertypes instantiated reflectively by frameworks
     * @param serializerTypeAnnotations type annotations triggering serialization/codec generation
     * @param proxyTypeAnnotations annotations triggering runtime subclass/interface proxying
     * @param reflectiveSerializerRules artifact rules activating reflective serializer awareness
     */
    public record Reflection(
            Set<String> payloadParamAnnotations,
            Set<String> instantiatedSupertypes,
            FqMatcher serializerTypeAnnotations,
            FqMatcher proxyTypeAnnotations,
            List<ArtifactRule> reflectiveSerializerRules
    ) {}

    /**
     * Configuration binding model rules.
     *
     * @param annotations type-level configuration annotations
     * @param fieldAnnotations field-level configuration binding annotations
     * @param namedComponentAnnotations annotations identifying named components
     * @param propertyRefAnnotations annotations referencing configuration properties
     */
    public record ConfigSection(
            Set<String> annotations,
            Set<String> fieldAnnotations,
            Set<String> namedComponentAnnotations,
            Set<String> propertyRefAnnotations
    ) {}

    /**
     * Entity, bean, field-DI, and stateful resource model rules.
     *
     * @param entityAnnotations persistence/table entity annotations
     * @param beanAnnotations managed bean annotations
     * @param fieldDiAnnotations field dependency-injection annotations
     * @param resourceTypes stateful resource types (loggers, executors, locks, clients, etc.)
     */
    public record Boilerplate(
            Set<String> entityAnnotations,
            Set<String> beanAnnotations,
            Set<String> fieldDiAnnotations,
            FqMatcher resourceTypes
    ) {}

    /**
     * Test framework model rules.
     *
     * @param mockAnnotations test mocking annotations
     */
    public record TestSection(
            Set<String> mockAnnotations
    ) {}

    /**
     * Declarative inert and lifecycle annotation classification rules.
     *
     * @param inertPackages package patterns whose annotations do not imply framework reachability
     * @param inertAnnotations specific annotation FQCNs/patterns that are inert
     * @param lifecycleAnnotations lifecycle callback/injection annotations (e.g. {@code @PostConstruct})
     */
    public record AnnotationsSection(
            FqMatcher inertPackages,
            FqMatcher inertAnnotations,
            FqMatcher lifecycleAnnotations
    ) {}

    private record ParsedPack(
            String name,
            Set<String> artifacts,
            Set<String> jarPrefixes,
            Map<String, Map<String, Set<String>>> lists,
            Map<String, Boolean> flags
    ) {
        boolean hasAnyRules() {
            for (var section : lists.values()) {
                for (var vals : section.values()) {
                    if (!vals.isEmpty()) {
                        return true;
                    }
                }
            }
            return flags.values().stream().anyMatch(Boolean::booleanValue);
        }
    }

    private final Roots roots;
    private final Reflection reflection;
    private final ConfigSection config;
    private final Boilerplate boilerplate;
    private final TestSection test;
    private final AnnotationsSection annotations;
    private final SemanticModels semanticModels;
    private final MetaAnnotationMode metaAnnotationMode;
    private final Set<String> activePackNames;

    private LibraryModels(
            Roots roots,
            Reflection reflection,
            ConfigSection config,
            Boilerplate boilerplate,
            TestSection test,
            AnnotationsSection annotations,
            SemanticModels semanticModels,
            MetaAnnotationMode metaAnnotationMode,
            Set<String> activePackNames
    ) {
        this.roots = roots;
        this.reflection = reflection;
        this.config = config;
        this.boilerplate = boilerplate;
        this.test = test;
        this.annotations = annotations;
        this.semanticModels = semanticModels;
        this.metaAnnotationMode = metaAnnotationMode;
        this.activePackNames = Collections.unmodifiableSet(new TreeSet<>(activePackNames));
    }

    /**
     * Returns {@code true} if any active {@code reflective_serializer} rule matches the supplied
     * external artifacts or classpath JAR filenames.
     *
     * @param externalArtifacts resolved dependency coordinates ({@code group:artifact[:version]})
     * @param classpathJarNames classpath JAR filenames
     * @return {@code true} when a reflective serializer is active for the unit
     */
    public boolean hasReflectiveSerializer(
            Collection<String> externalArtifacts,
            Collection<String> classpathJarNames
    ) {
        for (var rule : reflection.reflectiveSerializerRules()) {
            if (rule.matches(externalArtifacts, classpathJarNames)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} if any active {@code di_container} rule matches the supplied external
     * artifacts or classpath JAR filenames.
     *
     * @param externalArtifacts resolved dependency coordinates ({@code group:artifact[:version]})
     * @param classpathJarNames classpath JAR filenames
     * @return {@code true} when a DI container rule is active for the unit
     */
    public boolean hasDiContainer(
            Collection<String> externalArtifacts,
            Collection<String> classpathJarNames
    ) {
        for (var rule : roots.diContainerRules()) {
            if (rule.matches(externalArtifacts, classpathJarNames)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the sorted unmodifiable set of all built-in pack names bundled in this library.
     *
     * @return sorted set of built-in pack names
     */
    public static Set<String> builtinPackNames() {
        return Collections.unmodifiableSet(new TreeSet<>(loadBuiltinPacks().keySet()));
    }

    /**
     * Validates and normalizes a collection of pack names to disable.
     *
     * @param disableModels pack names requested to be disabled
     * @param source source label for error messages
     * @return sorted unmodifiable set of normalized disabled pack names
     */
    public static Set<String> resolveDisabledPacks(Collection<String> disableModels, String source) {
        if (disableModels == null || disableModels.isEmpty()) {
            return Set.of();
        }
        var builtins = loadBuiltinPacks();
        var disabled = new TreeSet<String>();
        for (var raw : disableModels) {
            var norm = normalizePackName(raw);
            if (!builtins.containsKey(norm)) {
                throw new ModelException(source + ": unknown model pack `" + raw
                        + "` in disable_models; known packs: " + String.join(", ", builtins.keySet()));
            }
            disabled.add(norm);
        }
        return Collections.unmodifiableSet(disabled);
    }

    /**
     * Loads built-in presets (minus {@code disabledPacks}), merges any external {@code modelFiles}
     * (supporting explicit paths and globs relative to {@code projectRoot}), and merges any inline
     * list/boolean overrides.
     *
     * @param projectRoot project root used to resolve relative {@code modelFiles} (may be {@code null})
     * @param disabledPacks built-in pack names to exclude (may be {@code null})
     * @param modelFiles explicit paths or glob patterns of additional {@code .toml} model files (may be {@code null})
     * @param inlineModels inline {@code section -> (key -> values)} overrides (may be {@code null})
     * @param inlineModelFlags inline {@code section.key -> boolean} overrides (may be {@code null})
     * @param mode meta-annotation expansion mode (defaults to {@link MetaAnnotationMode#ALL} when {@code null})
     * @return immutable compiled {@link LibraryModels}
     */
    public static LibraryModels load(
            Path projectRoot,
            Set<String> disabledPacks,
            List<String> modelFiles,
            Map<String, Map<String, List<String>>> inlineModels,
            Map<String, Boolean> inlineModelFlags,
            MetaAnnotationMode mode
    ) {
        var resolvedMode = mode != null ? mode : MetaAnnotationMode.ALL;
        var builtins = loadBuiltinPacks();
        var disabled = resolveDisabledPacks(disabledPacks, "configuration");

        var acc = new Accumulator();
        var activePacks = new TreeSet<String>();
        for (var e : builtins.entrySet()) {
            if (disabled.contains(e.getKey())) {
                continue;
            }
            acc.mergePack(e.getValue());
            activePacks.add(e.getKey());
        }

        if (modelFiles != null && !modelFiles.isEmpty()) {
            var loadedFiles = new LinkedHashSet<Path>();
            for (var spec : modelFiles) {
                for (var file : resolveModelFiles(projectRoot, spec)) {
                    if (loadedFiles.add(file)) {
                        acc.mergePack(parseModelFile(readUtf8(file), file.toString()));
                    }
                }
            }
        }

        var hasInlineLists = inlineModels != null && !inlineModels.isEmpty();
        var hasInlineFlags = inlineModelFlags != null && !inlineModelFlags.isEmpty();
        if (hasInlineLists || hasInlineFlags) {
            var listsToMerge = hasInlineLists ? inlineModels : Map.<String, Map<String, List<String>>>of();
            var flagsToMerge = hasInlineFlags ? inlineModelFlags : Map.<String, Boolean>of();
            validateInlineModels(listsToMerge, flagsToMerge);
            acc.merge(listsToMerge, flagsToMerge, new ArtifactRule(Set.of(), Set.of(), true));
        }

        return acc.build(resolvedMode, activePacks);
    }

    /**
     * Returns {@code true} if {@code section} is a recognized model section name.
     *
     * @param section TOML section name
     * @return {@code true} if valid
     */
    public static boolean isKnownModelSection(String section) {
        return section != null && KNOWN_LIST_KEYS.containsKey(section);
    }

    /**
     * Returns {@code true} if {@code key} is a recognized boolean flag in {@code section}.
     *
     * @param section TOML section name
     * @param key TOML key name
     * @return {@code true} if valid boolean key
     */
    public static boolean isKnownBoolKey(String section, String key) {
        var allowed = section != null ? KNOWN_BOOL_KEYS.get(section) : null;
        return allowed != null && key != null && allowed.contains(key);
    }

    /**
     * Returns {@code true} if {@code key} is a recognized string-list key in {@code section}.
     *
     * @param section TOML section name
     * @param key TOML key name
     * @return {@code true} if valid list key
     */
    public static boolean isKnownListKey(String section, String key) {
        var allowed = section != null ? KNOWN_LIST_KEYS.get(section) : null;
        return allowed != null && key != null && allowed.contains(key);
    }

    private static void validateInlineModels(
            Map<String, Map<String, List<String>>> inlineModels,
            Map<String, Boolean> inlineFlags
    ) {
        for (var sec : inlineModels.entrySet()) {
            var section = sec.getKey();
            if (!isKnownModelSection(section)) {
                throw new ModelException("inline models: unknown model section `[" + section + "]`");
            }
            for (var key : sec.getValue().keySet()) {
                if (!isKnownListKey(section, key)) {
                    throw new ModelException("inline models: unknown key `" + key + "` in `[" + section + "]`");
                }
            }
        }
        for (var flagKey : inlineFlags.keySet()) {
            var dot = flagKey.indexOf('.');
            if (dot <= 0 || dot >= flagKey.length() - 1) {
                throw new ModelException("inline models: invalid flag key `" + flagKey + "`");
            }
            var section = flagKey.substring(0, dot);
            var key = flagKey.substring(dot + 1);
            if (!isKnownModelSection(section)) {
                throw new ModelException("inline models: unknown model section `[" + section + "]`");
            }
            if (!isKnownBoolKey(section, key)) {
                throw new ModelException("inline models: unknown boolean key `" + key + "` in `[" + section + "]`");
            }
        }
    }

    private static String normalizePackName(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static Map<String, ParsedPack> loadBuiltinPacks() {
        var cached = cachedBuiltinPacks;
        if (cached != null) {
            return cached;
        }
        var indexText = readResource(INDEX_RESOURCE);
        var packs = new TreeMap<String, ParsedPack>();
        for (var rawLine : indexText.split("\n")) {
            var fileName = rawLine.trim();
            if (fileName.isEmpty()) {
                continue;
            }
            var toml = readResource(MODELS_RESOURCE_PREFIX + fileName);
            var pack = parseModelFile(toml, "built-in model `" + fileName + "`");
            if (pack.name() == null || pack.name().isEmpty()) {
                throw new ModelException("built-in model `" + fileName + "` must declare `[library]` with `name`");
            }
            if (!pack.hasAnyRules()) {
                throw new ModelException("built-in model `" + fileName + "` has no rules");
            }
            packs.put(normalizePackName(pack.name()), pack);
        }
        if (packs.isEmpty()) {
            throw new ModelException("no built-in library models found in " + INDEX_RESOURCE);
        }
        var unmodifiable = Collections.unmodifiableMap(packs);
        cachedBuiltinPacks = unmodifiable;
        return unmodifiable;
    }

    private static String readResource(String path) {
        try (var in = LibraryModels.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new ModelException("missing bundled resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ModelException("cannot read bundled resource " + path + ": " + e.getMessage(), e);
        }
    }

    private static String readUtf8(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ModelException("cannot read model file `" + file + "`: " + e.getMessage(), e);
        }
    }

    private static List<Path> resolveModelFiles(Path projectRoot, String spec) {
        if (spec == null || spec.isBlank()) {
            throw new ModelException("empty path in models.files");
        }
        var hasGlob = spec.indexOf('*') >= 0
                || spec.indexOf('?') >= 0
                || spec.indexOf('[') >= 0
                || spec.indexOf('{') >= 0;
        if (!hasGlob) {
            final Path rawPath;
            try {
                rawPath = Path.of(spec);
            } catch (InvalidPathException e) {
                throw new ModelException("invalid model file path `" + spec + "`: " + e.getMessage(), e);
            }
            var resolved = rawPath.isAbsolute() || projectRoot == null
                    ? rawPath.toAbsolutePath().normalize()
                    : projectRoot.resolve(rawPath).toAbsolutePath().normalize();
            if (!Files.isRegularFile(resolved)) {
                throw new ModelException("cannot read model file `" + resolved + "`: file does not exist");
            }
            return List.of(resolved);
        }
        var root = (projectRoot != null ? projectRoot : Path.of(".")).toAbsolutePath().normalize();
        final PathMatcher matcher;
        try {
            matcher = FileSystems.getDefault().getPathMatcher("glob:" + spec.replace('\\', '/'));
        } catch (PatternSyntaxException | InvalidPathException e) {
            throw new ModelException("invalid model file pattern `" + spec + "`: " + e.getMessage(), e);
        }
        var matches = new ArrayList<Path>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root)) {
                        var name = dir.getFileName();
                        if (name != null && SKIPPED_WALK_DIRS.contains(name.toString())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile()) {
                        var rel = Path.of(root.relativize(file).toString().replace('\\', '/'));
                        if (matcher.matches(rel)) {
                            matches.add(file.toAbsolutePath().normalize());
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new ModelException("cannot scan model files `" + spec + "`: " + e.getMessage(), e);
        }
        matches.sort(Path::compareTo);
        if (matches.isEmpty()) {
            throw new ModelException("model file pattern `" + spec + "` matched no files under " + root);
        }
        return matches;
    }

    private static ParsedPack parseModelFile(String text, String source) {
        String name = null;
        var artifacts = new TreeSet<String>();
        var jarPrefixes = new TreeSet<String>();
        var lists = new TreeMap<String, Map<String, Set<String>>>();
        var flags = new TreeMap<String, Boolean>();

        for (var entry : TomlReader.readEntries(text, source)) {
            var table = entry.table();
            var key = entry.key();
            if (table.isEmpty()) {
                throw new ModelException(source + ":" + entry.line()
                        + ": unexpected top-level key `" + key + "` in model file (expected a `[section]` header)");
            }
            if ("library".equals(table)) {
                switch (key) {
                    case "name" -> name = TomlReader.parseString(entry.rawValue(), source, entry.line());
                    case "artifacts" -> artifacts.addAll(TomlReader.parseStringList(entry.rawValue(), source, entry.line()));
                    case "jar_prefixes" -> {
                        for (var jp : TomlReader.parseStringList(entry.rawValue(), source, entry.line())) {
                            jarPrefixes.add(jp.toLowerCase(Locale.ROOT));
                        }
                    }
                    default -> throw new ModelException(source + ":" + entry.line()
                            + ": unknown key `" + key + "` in `[library]`");
                }
                continue;
            }
            if (!isKnownModelSection(table)) {
                throw new ModelException(source + ":" + entry.line() + ": unknown model section `[" + table + "]`");
            }
            if (isKnownBoolKey(table, key)) {
                flags.put(table + "." + key, TomlReader.parseBool(entry.rawValue(), source, entry.line()));
            } else if (isKnownListKey(table, key)) {
                var vals = TomlReader.parseStringList(entry.rawValue(), source, entry.line());
                lists.computeIfAbsent(table, k -> new TreeMap<>())
                        .computeIfAbsent(key, k -> new TreeSet<>())
                        .addAll(vals);
            } else {
                throw new ModelException(source + ":" + entry.line()
                        + ": unknown key `" + key + "` in `[" + table + "]`");
            }
        }
        return new ParsedPack(name, artifacts, jarPrefixes, lists, flags);
    }

    private static Set<String> unmodifiableSorted(Set<String> in) {
        if (in.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new TreeSet<>(in));
    }

    private static final class Accumulator {
        private final Map<String, Map<String, Set<String>>> lists = new TreeMap<>();
        private final List<ArtifactRule> reflectiveSerializerRules = new ArrayList<>();
        private final List<ArtifactRule> diContainerRules = new ArrayList<>();

        void mergePack(ParsedPack pack) {
            var hasFlag = Boolean.TRUE.equals(pack.flags().get("reflection.reflective_serializer"))
                    || Boolean.TRUE.equals(pack.flags().get("roots.di_container"));
            ArtifactRule rule = null;
            if (hasFlag) {
                var scoped = !pack.artifacts().isEmpty() || !pack.jarPrefixes().isEmpty();
                rule = new ArtifactRule(pack.artifacts(), pack.jarPrefixes(), !scoped);
            }
            merge(pack.lists(), pack.flags(), rule);
        }

        void merge(
                Map<String, ? extends Map<String, ? extends Collection<String>>> srcLists,
                Map<String, Boolean> srcFlags,
                ArtifactRule flagRule
        ) {
            for (var sec : srcLists.entrySet()) {
                var dstSec = lists.computeIfAbsent(sec.getKey(), k -> new TreeMap<>());
                for (var e : sec.getValue().entrySet()) {
                    dstSec.computeIfAbsent(e.getKey(), k -> new TreeSet<>()).addAll(e.getValue());
                }
            }
            if (flagRule != null) {
                if (Boolean.TRUE.equals(srcFlags.get("reflection.reflective_serializer"))) {
                    reflectiveSerializerRules.add(flagRule);
                }
                if (Boolean.TRUE.equals(srcFlags.get("roots.di_container"))) {
                    diContainerRules.add(flagRule);
                }
            }
        }

        private Set<String> get(String section, String key) {
            var sec = lists.get(section);
            if (sec == null) {
                return Set.of();
            }
            var vals = sec.get(key);
            return vals == null ? Set.of() : vals;
        }

        LibraryModels build(MetaAnnotationMode mode, Set<String> activePacks) {
            var memberRefSpecs = new TreeSet<>(get("roots", "member_ref_attributes"));
            memberRefSpecs.addAll(get("test", "member_ref_annotations"));
            var roots = new Roots(
                    FqMatcher.compile(get("roots", "entry_annotations")),
                    FqMatcher.compile(get("roots", "instantiated_annotations")),
                    FqMatcher.compile(get("roots", "binding_annotations")),
                    FqMatcher.compile(get("roots", "entry_supertypes")),
                    compileAttrSpecs(memberRefSpecs),
                    compileAttrSpecs(get("roots", "expr_ref_attributes")),
                    List.copyOf(diContainerRules)
            );
            var reflection = new Reflection(
                    unmodifiableSorted(get("reflection", "payload_param_annotations")),
                    unmodifiableSorted(get("reflection", "instantiated_supertypes")),
                    FqMatcher.compile(get("reflection", "serializer_type_annotations")),
                    FqMatcher.compile(get("reflection", "proxy_type_annotations")),
                    List.copyOf(reflectiveSerializerRules)
            );
            var config = new ConfigSection(
                    unmodifiableSorted(get("config", "annotations")),
                    unmodifiableSorted(get("config", "field_annotations")),
                    unmodifiableSorted(get("config", "named_component_annotations")),
                    unmodifiableSorted(get("config", "property_ref_annotations"))
            );
            var boilerplate = new Boilerplate(
                    unmodifiableSorted(get("boilerplate", "entity_annotations")),
                    unmodifiableSorted(get("boilerplate", "bean_annotations")),
                    unmodifiableSorted(get("boilerplate", "field_di_annotations")),
                    FqMatcher.compile(get("boilerplate", "resource_types"))
            );
            var test = new TestSection(
                    unmodifiableSorted(get("test", "mock_annotations"))
            );
            var annotations = new AnnotationsSection(
                    FqMatcher.compile(get("annotations", "inert_packages")),
                    FqMatcher.compile(get("annotations", "inert_annotations")),
                    FqMatcher.compile(get("annotations", "lifecycle_annotations"))
            );
            var semantic = new SemanticModels(
                    get("async", "blocking_calls"),
                    get("async", "non_blocking_calls"),
                    get("async", "reactive_types"),
                    get("async", "async_callback_owners"),
                    get("async", "async_handler_supertypes"),
                    get("async", "offload_methods"),
                    get("async", "scheduler_methods"),
                    get("async", "blocking_schedulers"),
                    get("time_in_test", "clocks"),
                    get("time_in_test", "sleep")
            );
            return new LibraryModels(roots, reflection, config, boilerplate, test, annotations, semantic, mode, activePacks);
        }

        private static Map<String, Set<String>> compileAttrSpecs(Set<String> specs) {
            if (specs.isEmpty()) {
                return Map.of();
            }
            var map = new TreeMap<String, Set<String>>();
            for (var spec : specs) {
                var hash = spec.indexOf('#');
                if (hash > 0 && hash < spec.length() - 1) {
                    map.computeIfAbsent(spec.substring(0, hash), k -> new TreeSet<>())
                            .add(spec.substring(hash + 1));
                } else if (!spec.isBlank()) {
                    map.computeIfAbsent(spec.trim(), k -> new TreeSet<>()).add("*");
                }
            }
            var out = new TreeMap<String, Set<String>>();
            for (var e : map.entrySet()) {
                out.put(e.getKey(), Collections.unmodifiableSet(e.getValue()));
            }
            return Collections.unmodifiableMap(out);
        }
    }
}
