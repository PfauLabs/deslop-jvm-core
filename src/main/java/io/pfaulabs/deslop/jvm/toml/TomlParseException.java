package io.pfaulabs.deslop.jvm.toml;

import java.io.Serial;
import lombok.Getter;
import lombok.experimental.Accessors;

/**
 * Thrown when {@link TomlReader} encounters malformed TOML syntax or an unexpected value type.
 */
@Getter
@Accessors(fluent = true)
public final class TomlParseException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    private final String source;
    private final int line;

    /**
     * Creates a parse exception referencing {@code source} at 1-based {@code line}.
     *
     * @param source human-readable source name (file path or label)
     * @param line 1-based line number in {@code source}
     * @param detail description of the syntax or type error
     */
    public TomlParseException(String source, int line, String detail) {
        super(source + ":" + line + ": " + detail);
        this.source = source;
        this.line = line;
    }

    /**
     * Creates a parse exception referencing {@code source} at 1-based {@code line} with a cause.
     *
     * @param source human-readable source name (file path or label)
     * @param line 1-based line number in {@code source}
     * @param detail description of the syntax or type error
     * @param cause underlying cause
     */
    public TomlParseException(String source, int line, String detail, Throwable cause) {
        super(source + ":" + line + ": " + detail, cause);
        this.source = source;
        this.line = line;
    }
}
