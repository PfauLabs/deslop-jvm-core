package io.pfaulabs.deslop.jvm.model;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Controls how composed meta-annotations are expanded when matching framework annotations.
 */
public enum MetaAnnotationMode {
    /** Expand both project-declared and external library meta-annotations. */
    ALL,
    /** Expand only meta-annotations declared inside the analyzed project. */
    PROJECT,
    /** Do not expand meta-annotations; match direct annotations only. */
    OFF;

    /**
     * Parses a configuration string ({@code all}, {@code project}, or {@code off}; case-insensitive).
     * Null or blank defaults to {@link #ALL}.
     *
     * @param raw raw string value
     * @param source source label for error messages
     * @return parsed mode
     */
    public static MetaAnnotationMode parse(@Nullable String raw, String source) {
        if (raw == null || raw.isBlank()) {
            return ALL;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "all" -> ALL;
            case "project" -> PROJECT;
            case "off" -> OFF;
            default ->
                throw new ModelException(
                        source + ": unknown meta_annotations mode `" + raw + "`; expected all, project, or off");
        };
    }
}
