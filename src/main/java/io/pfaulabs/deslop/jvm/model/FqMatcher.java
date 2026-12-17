package io.pfaulabs.deslop.jvm.model;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Immutable, deterministic matcher for exact fully-qualified names and trailing {@code *} wildcard
 * prefixes (for example {@code org.springframework.boot.autoconfigure.condition.*}).
 */
@Getter
@Accessors(fluent = true)
public final class FqMatcher {
    /** Empty matcher that matches nothing. */
    public static final FqMatcher EMPTY = new FqMatcher(Set.of(), List.of());

    private final Set<String> exact;
    private final List<String> prefixes;

    private FqMatcher(Set<String> exact, List<String> prefixes) {
        this.exact = exact;
        this.prefixes = prefixes;
    }

    /**
     * Compiles a collection of exact FQCNs and trailing-{@code *} wildcard specifications.
     *
     * @param specs specification strings
     * @return immutable compiled matcher
     */
    public static FqMatcher compile(Collection<String> specs) {
        if (specs == null || specs.isEmpty()) {
            return EMPTY;
        }
        var exact = new TreeSet<String>();
        var prefixes = new TreeSet<String>();
        for (var s : specs) {
            if (s == null || s.isEmpty()) {
                continue;
            }
            if (s.endsWith("*")) {
                prefixes.add(s.substring(0, s.length() - 1));
            } else {
                exact.add(s);
            }
        }
        if (exact.isEmpty() && prefixes.isEmpty()) {
            return EMPTY;
        }
        return new FqMatcher(Collections.unmodifiableSet(exact), List.copyOf(prefixes));
    }

    /**
     * Returns {@code true} when this matcher has no exact names or wildcard prefixes.
     *
     * @return {@code true} if empty
     */
    public boolean isEmpty() {
        return exact.isEmpty() && prefixes.isEmpty();
    }

    /**
     * Returns {@code true} if {@code fq} matches an exact entry or starts with a compiled prefix.
     *
     * @param fq fully-qualified name to test
     * @return {@code true} when matched
     */
    public boolean matches(String fq) {
        if (fq == null || fq.isEmpty()) {
            return false;
        }
        if (exact.contains(fq)) {
            return true;
        }
        for (var p : prefixes) {
            if (fq.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof FqMatcher other)) {
            return false;
        }
        return exact.equals(other.exact) && prefixes.equals(other.prefixes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(exact, prefixes);
    }

    @Override
    public String toString() {
        return "FqMatcher[exact=" + exact + ", prefixes=" + prefixes + "]";
    }
}
