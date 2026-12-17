package io.pfaulabs.deslop.jvm.model;

import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Matches a compilation unit's resolved dependency coordinates ({@code group:artifact} or
 * {@code group:*}) or classpath JAR filenames to scope unit-wide flags such as
 * {@code reflective_serializer} and {@code di_container}.
 *
 * @param artifacts exact {@code group:artifact} coordinates or {@code group:*} wildcards
 * @param jarPrefixes lowercase JAR filename prefixes used as a classpath fallback
 * @param alwaysActive {@code true} when declared in an unscoped project-local model
 */
public record ArtifactRule(Set<String> artifacts, Set<String> jarPrefixes, boolean alwaysActive) {
    /** Canonical constructor normalizing sets to deterministic unmodifiable sorted sets. */
    public ArtifactRule {
        artifacts = sortedUnmodifiable(artifacts, false);
        jarPrefixes = sortedUnmodifiable(jarPrefixes, true);
    }

    /**
     * Returns {@code true} if this rule is always active or matches any resolved artifact
     * coordinate or classpath JAR filename.
     *
     * @param externalArtifacts resolved dependency coordinates ({@code group:artifact[:version]})
     * @param classpathJarNames classpath JAR filenames (basename, case-insensitive)
     * @return {@code true} when matched
     */
    public boolean matches(Collection<String> externalArtifacts, Collection<String> classpathJarNames) {
        if (alwaysActive) {
            return true;
        }
        if (externalArtifacts != null) {
            for (var art : externalArtifacts) {
                if (art != null && matchesArtifact(art)) {
                    return true;
                }
            }
        }
        if (classpathJarNames != null) {
            for (var jar : classpathJarNames) {
                if (jar == null) {
                    continue;
                }
                var lower = jar.toLowerCase(Locale.ROOT);
                for (var prefix : jarPrefixes) {
                    if (lower.startsWith(prefix)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean matchesArtifact(String gav) {
        var firstColon = gav.indexOf(':');
        if (firstColon <= 0) {
            return false;
        }
        var secondColon = gav.indexOf(':', firstColon + 1);
        var groupArtifact = secondColon > firstColon ? gav.substring(0, secondColon) : gav;
        var group = gav.substring(0, firstColon);
        for (var spec : artifacts) {
            if (spec.endsWith(":*")) {
                if (group.equals(spec.substring(0, spec.length() - 2))) {
                    return true;
                }
            } else if (groupArtifact.equals(spec)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> sortedUnmodifiable(Set<String> in, boolean lowercase) {
        if (in == null || in.isEmpty()) {
            return Set.of();
        }
        var sorted = new TreeSet<String>();
        for (var item : in) {
            if (item != null) {
                sorted.add(lowercase ? item.toLowerCase(Locale.ROOT) : item);
            }
        }
        return Collections.unmodifiableSet(sorted);
    }
}
