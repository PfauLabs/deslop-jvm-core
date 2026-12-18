package io.pfaulabs.deslop.jvm.internal;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Internal helpers for building deterministic, unmodifiable sorted collections in record compact
 * constructors across {@code deslop-jvm-core} packages.
 */
@UtilityClass
public final class FrozenCollections {

    /**
     * Returns an unmodifiable sorted {@link Set} containing all non-null elements of {@code in},
     * or {@link Set#of()} when empty.
     *
     * @param in source collection (may be {@code null} or contain {@code null} elements)
     * @return immutable deterministic sorted set
     */
    public static Set<String> sortedSet(@Nullable Collection<? extends @Nullable String> in) {
        if (in == null || in.isEmpty()) {
            return Set.of();
        }
        var sorted = new TreeSet<String>();
        for (var item : in) {
            if (item != null) {
                sorted.add(item);
            }
        }
        return sorted.isEmpty() ? Set.of() : Collections.unmodifiableSet(sorted);
    }

    /**
     * Returns an unmodifiable sorted {@link Map} whose values are unmodifiable sorted sets,
     * skipping {@code null} keys and {@code null} value elements.
     *
     * @param in source map (may be {@code null})
     * @return immutable deterministic nested map
     */
    public static Map<String, Set<String>> nestedSortedSetMap(@Nullable Map<String, Set<String>> in) {
        if (in == null || in.isEmpty()) {
            return Map.of();
        }
        var out = new TreeMap<String, Set<String>>();
        for (var e : in.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey(), sortedSet(e.getValue()));
            }
        }
        return out.isEmpty() ? Map.of() : Collections.unmodifiableMap(out);
    }
}
