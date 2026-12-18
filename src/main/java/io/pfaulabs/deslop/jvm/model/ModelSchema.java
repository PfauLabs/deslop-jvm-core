package io.pfaulabs.deslop.jvm.model;

import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Schema registry and inline-override validator for declarative JVM library models.
 */
@UtilityClass
final class ModelSchema {
    static final String REFLECTIVE_SERIALIZER = "reflection.reflective_serializer";
    static final String DI_CONTAINER = "roots.di_container";

    private static final Map<String, Set<String>> KNOWN_LIST_KEYS = Map.of(
            "roots",
                    Set.of(
                            "entry_annotations",
                            "instantiated_annotations",
                            "binding_annotations",
                            "entry_supertypes",
                            "member_ref_attributes",
                            "expr_ref_attributes"),
            "reflection",
                    Set.of(
                            "payload_param_annotations", "instantiated_supertypes",
                            "serializer_type_annotations", "proxy_type_annotations"),
            "config",
                    Set.of(
                            "annotations",
                            "field_annotations",
                            "named_component_annotations",
                            "property_ref_annotations"),
            "boilerplate", Set.of("entity_annotations", "bean_annotations", "field_di_annotations", "resource_types"),
            "async",
                    Set.of(
                            "blocking_calls",
                            "non_blocking_calls",
                            "reactive_types",
                            "async_callback_owners",
                            "async_handler_supertypes",
                            "offload_methods",
                            "scheduler_methods",
                            "blocking_schedulers"),
            "time_in_test", Set.of("clocks", "sleep"),
            "test", Set.of("mock_annotations", "member_ref_annotations"),
            "annotations", Set.of("inert_packages", "inert_annotations", "lifecycle_annotations"));

    private static final Map<String, Set<String>> KNOWN_BOOL_KEYS = Map.of(
            "roots", Set.of("di_container"),
            "reflection", Set.of("reflective_serializer"));

    static boolean isKnownModelSection(@Nullable String section) {
        return section != null && (KNOWN_LIST_KEYS.containsKey(section) || KNOWN_BOOL_KEYS.containsKey(section));
    }

    static boolean isKnownBoolKey(@Nullable String section, @Nullable String key) {
        var allowed = section != null ? KNOWN_BOOL_KEYS.get(section) : null;
        return allowed != null && key != null && allowed.contains(key);
    }

    static boolean isKnownListKey(@Nullable String section, @Nullable String key) {
        var allowed = section != null ? KNOWN_LIST_KEYS.get(section) : null;
        return allowed != null && key != null && allowed.contains(key);
    }

    static void validateInlineModels(
            @Nullable Map<String, Map<String, List<String>>> inlineModels, @Nullable Map<String, Boolean> inlineFlags) {
        if (inlineModels != null) {
            for (var sec : inlineModels.entrySet()) {
                var section = sec.getKey();
                if (!isKnownModelSection(section)) {
                    throw new ModelException("inline models: unknown model section `[" + section + "]`");
                }
                var entries = sec.getValue();
                if (entries == null) {
                    continue;
                }
                for (var key : entries.keySet()) {
                    if (!isKnownListKey(section, key)) {
                        throw new ModelException("inline models: unknown key `" + key + "` in `[" + section + "]`");
                    }
                }
            }
        }
        if (inlineFlags != null) {
            for (var flagKey : inlineFlags.keySet()) {
                if (flagKey == null) {
                    throw new ModelException("inline models: invalid flag key `null`");
                }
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
    }
}
