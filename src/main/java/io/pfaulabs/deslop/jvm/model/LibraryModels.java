package io.pfaulabs.deslop.jvm.model;

import io.pfaulabs.deslop.jvm.internal.FrozenCollections;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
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
@EqualsAndHashCode
@ToString
public final class LibraryModels {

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
    ) {
        /** Canonical constructor normalizing collections to deterministic unmodifiable views. */
        public Roots {
            entryAnnotations = entryAnnotations != null ? entryAnnotations : FqMatcher.EMPTY;
            instantiatedAnnotations = instantiatedAnnotations != null ? instantiatedAnnotations : FqMatcher.EMPTY;
            bindingAnnotations = bindingAnnotations != null ? bindingAnnotations : FqMatcher.EMPTY;
            entrySupertypes = entrySupertypes != null ? entrySupertypes : FqMatcher.EMPTY;
            memberRefAttributes = FrozenCollections.nestedSortedSetMap(memberRefAttributes);
            exprRefAttributes = FrozenCollections.nestedSortedSetMap(exprRefAttributes);
            diContainerRules = diContainerRules == null || diContainerRules.isEmpty()
                    ? List.of() : List.copyOf(diContainerRules);
        }
    }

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
    ) {
        /** Canonical constructor normalizing collections to deterministic unmodifiable views. */
        public Reflection {
            payloadParamAnnotations = FrozenCollections.sortedSet(payloadParamAnnotations);
            instantiatedSupertypes = FrozenCollections.sortedSet(instantiatedSupertypes);
            serializerTypeAnnotations = serializerTypeAnnotations != null ? serializerTypeAnnotations : FqMatcher.EMPTY;
            proxyTypeAnnotations = proxyTypeAnnotations != null ? proxyTypeAnnotations : FqMatcher.EMPTY;
            reflectiveSerializerRules = reflectiveSerializerRules == null || reflectiveSerializerRules.isEmpty()
                    ? List.of() : List.copyOf(reflectiveSerializerRules);
        }
    }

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
    ) {
        /** Canonical constructor normalizing sets to deterministic unmodifiable sorted sets. */
        public ConfigSection {
            annotations = FrozenCollections.sortedSet(annotations);
            fieldAnnotations = FrozenCollections.sortedSet(fieldAnnotations);
            namedComponentAnnotations = FrozenCollections.sortedSet(namedComponentAnnotations);
            propertyRefAnnotations = FrozenCollections.sortedSet(propertyRefAnnotations);
        }
    }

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
    ) {
        /** Canonical constructor normalizing collections to deterministic unmodifiable views. */
        public Boilerplate {
            entityAnnotations = FrozenCollections.sortedSet(entityAnnotations);
            beanAnnotations = FrozenCollections.sortedSet(beanAnnotations);
            fieldDiAnnotations = FrozenCollections.sortedSet(fieldDiAnnotations);
            resourceTypes = resourceTypes != null ? resourceTypes : FqMatcher.EMPTY;
        }
    }

    /**
     * Test framework model rules.
     *
     * @param mockAnnotations test mocking annotations
     */
    public record TestSection(Set<String> mockAnnotations) {
        /** Canonical constructor normalizing sets to deterministic unmodifiable sorted sets. */
        public TestSection {
            mockAnnotations = FrozenCollections.sortedSet(mockAnnotations);
        }
    }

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
    ) {
        /** Canonical constructor defaulting null matchers to {@link FqMatcher#EMPTY}. */
        public AnnotationsSection {
            inertPackages = inertPackages != null ? inertPackages : FqMatcher.EMPTY;
            inertAnnotations = inertAnnotations != null ? inertAnnotations : FqMatcher.EMPTY;
            lifecycleAnnotations = lifecycleAnnotations != null ? lifecycleAnnotations : FqMatcher.EMPTY;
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
        this.activePackNames = FrozenCollections.sortedSet(activePackNames);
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
        return matchesAny(reflection.reflectiveSerializerRules(), externalArtifacts, classpathJarNames);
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
        return matchesAny(roots.diContainerRules(), externalArtifacts, classpathJarNames);
    }

    /**
     * Returns the sorted unmodifiable set of all built-in pack names bundled in this library.
     *
     * @return sorted set of built-in pack names
     */
    public static Set<String> builtinPackNames() {
        return Collections.unmodifiableSet(new TreeSet<>(ModelPackLoader.loadBuiltinPacks().keySet()));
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
        var builtins = ModelPackLoader.loadBuiltinPacks();
        var disabled = new TreeSet<String>();
        for (var raw : disableModels) {
            var norm = ModelPackLoader.normalizePackName(raw);
            if (!builtins.containsKey(norm)) {
                throw new ModelException(source + ": unknown model pack `" + raw
                        + "` in disable_models; known packs: " + String.join(", ", builtins.keySet()));
            }
            disabled.add(norm);
        }
        return Collections.unmodifiableSet(disabled);
    }

    /**
     * Loads all built-in library models with default settings and {@link MetaAnnotationMode#ALL}.
     *
     * @return immutable compiled {@link LibraryModels}
     */
    public static LibraryModels loadDefaults() {
        return load(null, null, null, null, null, MetaAnnotationMode.ALL);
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
        var builtins = ModelPackLoader.loadBuiltinPacks();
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
                for (var file : ModelPackLoader.resolveModelFiles(projectRoot, spec)) {
                    if (loadedFiles.add(file)) {
                        acc.mergePack(ModelPackLoader.parseModelFile(ModelPackLoader.readUtf8(file), file.toString()));
                    }
                }
            }
        }

        var hasInlineLists = inlineModels != null && !inlineModels.isEmpty();
        var hasInlineFlags = inlineModelFlags != null && !inlineModelFlags.isEmpty();
        if (hasInlineLists || hasInlineFlags) {
            ModelSchema.validateInlineModels(inlineModels, inlineModelFlags);
            acc.merge(inlineModels, inlineModelFlags, new ArtifactRule(Set.of(), Set.of(), true));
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
        return ModelSchema.isKnownModelSection(section);
    }

    /**
     * Returns {@code true} if {@code key} is a recognized boolean flag in {@code section}.
     *
     * @param section TOML section name
     * @param key TOML key name
     * @return {@code true} if valid boolean key
     */
    public static boolean isKnownBoolKey(String section, String key) {
        return ModelSchema.isKnownBoolKey(section, key);
    }

    /**
     * Returns {@code true} if {@code key} is a recognized string-list key in {@code section}.
     *
     * @param section TOML section name
     * @param key TOML key name
     * @return {@code true} if valid list key
     */
    public static boolean isKnownListKey(String section, String key) {
        return ModelSchema.isKnownListKey(section, key);
    }

    private static boolean matchesAny(
            List<ArtifactRule> rules,
            Collection<String> externalArtifacts,
            Collection<String> classpathJarNames
    ) {
        for (var rule : rules) {
            if (rule.matches(externalArtifacts, classpathJarNames)) {
                return true;
            }
        }
        return false;
    }

    private static final class Accumulator {
        private final Map<String, Map<String, Set<String>>> lists = new TreeMap<>();
        private final List<ArtifactRule> reflectiveSerializerRules = new ArrayList<>();
        private final List<ArtifactRule> diContainerRules = new ArrayList<>();

        void mergePack(ModelPackLoader.ParsedPack pack) {
            var hasFlag = Boolean.TRUE.equals(pack.flags().get(ModelSchema.REFLECTIVE_SERIALIZER))
                    || Boolean.TRUE.equals(pack.flags().get(ModelSchema.DI_CONTAINER));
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
            if (srcLists != null) {
                for (var sec : srcLists.entrySet()) {
                    if (sec.getKey() == null || sec.getValue() == null) {
                        continue;
                    }
                    var dstSec = lists.computeIfAbsent(sec.getKey(), k -> new TreeMap<>());
                    for (var e : sec.getValue().entrySet()) {
                        if (e.getKey() == null || e.getValue() == null) {
                            continue;
                        }
                        var dst = dstSec.computeIfAbsent(e.getKey(), k -> new TreeSet<>());
                        for (var val : e.getValue()) {
                            if (val != null) {
                                dst.add(val);
                            }
                        }
                    }
                }
            }
            if (flagRule != null && srcFlags != null) {
                if (Boolean.TRUE.equals(srcFlags.get(ModelSchema.REFLECTIVE_SERIALIZER))) {
                    reflectiveSerializerRules.add(flagRule);
                }
                if (Boolean.TRUE.equals(srcFlags.get(ModelSchema.DI_CONTAINER))) {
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
                    diContainerRules
            );
            var reflection = new Reflection(
                    get("reflection", "payload_param_annotations"),
                    get("reflection", "instantiated_supertypes"),
                    FqMatcher.compile(get("reflection", "serializer_type_annotations")),
                    FqMatcher.compile(get("reflection", "proxy_type_annotations")),
                    reflectiveSerializerRules
            );
            var config = new ConfigSection(
                    get("config", "annotations"),
                    get("config", "field_annotations"),
                    get("config", "named_component_annotations"),
                    get("config", "property_ref_annotations")
            );
            var boilerplate = new Boilerplate(
                    get("boilerplate", "entity_annotations"),
                    get("boilerplate", "bean_annotations"),
                    get("boilerplate", "field_di_annotations"),
                    FqMatcher.compile(get("boilerplate", "resource_types"))
            );
            var test = new TestSection(get("test", "mock_annotations"));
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
            return map;
        }
    }
}
