package io.pfaulabs.deslop.jvm.toml;

import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Dependency-free strict subset TOML reader shared by configuration files and declarative library
 * model packs. Supports top-level keys, {@code [table]} / {@code [section.subsection]} headers,
 * single- and double-quoted strings, booleans, and single- or multi-line string arrays.
 */
@UtilityClass
public final class TomlReader {
    /**
     * A single parsed key-value entry in a TOML document.
     *
     * @param table enclosing {@code [table]} header, or {@code ""} for top-level entries
     * @param key trimmed key name
     * @param rawValue trimmed raw value text (joined across lines for multi-line arrays)
     * @param line 1-based line number where the key appeared
     */
    public record Entry(String table, String key, String rawValue, int line) {}

    /**
     * Parses all key-value entries from {@code text}.
     *
     * @param text full TOML document text
     * @param source human-readable source identifier used in {@link TomlParseException} messages
     * @return immutable list of parsed entries in document order
     */
    public static List<Entry> readEntries(String text, String source) {
        var entries = new ArrayList<Entry>();
        var rawLines = text.split("\n", -1);
        var currentTable = "";
        var i = 0;
        while (i < rawLines.length) {
            var lineNum = i + 1;
            var line = stripComment(rawLines[i]).trim();
            i++;
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[")) {
                currentTable = parseTableHeader(line, source, lineNum);
                continue;
            }
            var eq = line.indexOf('=');
            if (eq <= 0) {
                throw new TomlParseException(source, lineNum, "expected `key = value`, got `" + line + "`");
            }
            var key = line.substring(0, eq).trim();
            var rawVal = line.substring(eq + 1).trim();
            if (rawVal.startsWith("[")) {
                var depth = bracketDepthDelta(rawVal);
                if (depth > 0) {
                    var valBuf = new StringBuilder(rawVal);
                    while (i < rawLines.length && depth > 0) {
                        var cont = stripComment(rawLines[i]).trim();
                        i++;
                        if (!cont.isEmpty()) {
                            valBuf.append(' ').append(cont);
                            depth += bracketDepthDelta(cont);
                        }
                    }
                    if (depth > 0) {
                        throw new TomlParseException(source, lineNum, "unterminated array for key `" + key + "`");
                    }
                    rawVal = valBuf.toString();
                }
            }
            entries.add(new Entry(currentTable, key, rawVal, lineNum));
        }
        return List.copyOf(entries);
    }

    /**
     * Parses a strict TOML boolean ({@code true} or {@code false}).
     *
     * @param val trimmed raw value
     * @param source source identifier for error reporting
     * @param line 1-based line number for error reporting
     * @return parsed boolean value
     */
    public static boolean parseBool(@Nullable String val, String source, int line) {
        if ("true".equals(val)) {
            return true;
        }
        if ("false".equals(val)) {
            return false;
        }
        throw new TomlParseException(source, line, "expected boolean, got `" + val + "`");
    }

    /**
     * Parses a single- or double-quoted TOML string.
     *
     * @param val trimmed raw value
     * @param source source identifier for error reporting
     * @param line 1-based line number for error reporting
     * @return unescaped string value
     */
    public static String parseString(@Nullable String val, String source, int line) {
        if (val == null || val.isEmpty()) {
            throw new TomlParseException(source, line, "expected string, got `" + val + "`");
        }
        var q = val.charAt(0);
        if (q != '"' && q != '\'') {
            throw new TomlParseException(source, line, "expected string, got `" + val + "`");
        }
        var sb = new StringBuilder(val.length());
        var endIdx = parseQuotedString(val, 0, q, sb, source, line);
        if (endIdx != val.length()) {
            throw new TomlParseException(source, line, "unexpected trailing characters in string `" + val + "`");
        }
        return sb.toString();
    }

    /**
     * Parses a TOML array of single- or double-quoted strings.
     *
     * @param val trimmed raw value
     * @param source source identifier for error reporting
     * @param line 1-based line number for error reporting
     * @return immutable list of parsed strings
     */
    public static List<String> parseStringList(@Nullable String val, String source, int line) {
        if (val == null || !val.startsWith("[") || !val.endsWith("]")) {
            throw new TomlParseException(source, line, "expected array of strings, got `" + val + "`");
        }
        var inner = val.substring(1, val.length() - 1).trim();
        if (inner.isEmpty()) {
            return List.of();
        }
        var out = new ArrayList<String>();
        var idx = 0;
        var n = inner.length();
        while (idx < n) {
            while (idx < n && Character.isWhitespace(inner.charAt(idx))) {
                idx++;
            }
            if (idx >= n) {
                break;
            }
            var q = inner.charAt(idx);
            if (q != '"' && q != '\'') {
                throw new TomlParseException(
                        source, line, "expected quoted string in array, got `" + inner.substring(idx) + "`");
            }
            var sb = new StringBuilder();
            idx = parseQuotedString(inner, idx, q, sb, source, line);
            out.add(sb.toString());
            while (idx < n && Character.isWhitespace(inner.charAt(idx))) {
                idx++;
            }
            if (idx < n) {
                if (inner.charAt(idx) != ',') {
                    throw new TomlParseException(source, line, "expected `,` between array items");
                }
                idx++;
            }
        }
        return List.copyOf(out);
    }

    /**
     * Strips any trailing {@code #} comment outside quoted string literals from a single line.
     *
     * @param line raw source line
     * @return line prefix preceding the first unquoted {@code #}
     */
    public static String stripComment(String line) {
        var i = 0;
        var len = line.length();
        while (i < len) {
            var c = line.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipQuoted(line, i);
            } else if (c == '#') {
                return line.substring(0, i);
            } else {
                i++;
            }
        }
        return line;
    }

    private static String parseTableHeader(String line, String source, int lineNum) {
        if (!line.endsWith("]")) {
            throw new TomlParseException(source, lineNum, "malformed TOML table header `" + line + "`");
        }
        var header = line.substring(1, line.length() - 1).trim();
        if (header.isEmpty()) {
            throw new TomlParseException(source, lineNum, "empty TOML table header");
        }
        if (header.indexOf('[') >= 0 || header.indexOf(']') >= 0) {
            throw new TomlParseException(source, lineNum, "malformed TOML table header `" + line + "`");
        }
        return header;
    }

    private static int bracketDepthDelta(String s) {
        var delta = 0;
        var i = 0;
        var len = s.length();
        while (i < len) {
            var c = s.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipQuoted(s, i);
            } else {
                if (c == '[') {
                    delta++;
                } else if (c == ']') {
                    delta--;
                }
                i++;
            }
        }
        return delta;
    }

    private static int skipQuoted(String s, int start) {
        var quote = s.charAt(start);
        var len = s.length();
        if (quote == '\'') {
            var close = s.indexOf('\'', start + 1);
            return close < 0 ? len : close + 1;
        }
        var i = start + 1;
        while (i < len) {
            var c = s.charAt(i++);
            if (c == '\\' && i < len) {
                i++;
            } else if (c == '"') {
                return i;
            }
        }
        return len;
    }

    private static int parseQuotedString(
            String text,
            int startIdx,
            char quote,
            StringBuilder out,
            String source,
            int line
    ) {
        var idx = startIdx + 1;
        var n = text.length();
        while (idx < n) {
            var c = text.charAt(idx++);
            if (quote == '"' && c == '\\') {
                if (idx >= n) {
                    throw new TomlParseException(source, line, "unterminated escape sequence in string");
                }
                idx = appendUnescaped(text, idx, out, source, line);
            } else if (c == quote) {
                return idx;
            } else {
                out.append(c);
            }
        }
        throw new TomlParseException(source, line, "unterminated string");
    }

    private static int appendUnescaped(String text, int idx, StringBuilder out, String source, int line) {
        var esc = text.charAt(idx++);
        switch (esc) {
            case 'n' -> out.append('\n');
            case 't' -> out.append('\t');
            case 'r' -> out.append('\r');
            case 'b' -> out.append('\b');
            case 'f' -> out.append('\f');
            case '\\' -> out.append('\\');
            case '"' -> out.append('"');
            case 'u' -> {
                if (idx + 4 > text.length()) {
                    throw new TomlParseException(source, line, "incomplete \\uXXXX escape sequence");
                }
                var cp = 0;
                for (var k = 0; k < 4; k++) {
                    var digit = hexDigit(text.charAt(idx + k));
                    if (digit < 0) {
                        throw new TomlParseException(source, line, "invalid hex digit in \\uXXXX escape sequence");
                    }
                    cp = (cp << 4) | digit;
                }
                out.append((char) cp);
                return idx + 4;
            }
            default -> throw new TomlParseException(source, line, "unknown escape sequence `\\" + esc + "`");
        }
        return idx;
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }
}
