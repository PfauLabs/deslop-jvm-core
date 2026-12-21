package io.pfaulabs.deslop.jvm.scan;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Lightweight zero-dependency scanner for GraalVM Native Image metadata files
 * ({@code jni-config.json}, {@code reflect-config.json}, and {@code reachability-metadata.json})
 * extracting declared type/member entries ({@code methods}, {@code fields}, and
 * {@code allDeclaredFields}/{@code allPublicFields}).
 */
@UtilityClass
public final class NativeImageMetadataScanner {

    /**
     * Scans a GraalVM Native Image metadata JSON document into deterministic output collections.
     *
     * @param content raw JSON text
     * @param outFqNames destination for discovered class FQCNs ({@code $} normalized to {@code .})
     * @param outTypeMembers destination for explicit {@code fqName -> memberNames} entries
     * @param outAllFieldsTypes destination for types declaring {@code allDeclaredFields} or {@code allPublicFields}
     */
    public static void scanContent(
            @Nullable String content,
            Set<String> outFqNames,
            Map<String, Set<String>> outTypeMembers,
            Set<String> outAllFieldsTypes) {
        if (content == null || content.isBlank()) {
            return;
        }
        var root = new JsonParser(content).parseValue();
        if (root instanceof List<?> list) {
            scanEntryList(list, outFqNames, outTypeMembers, outAllFieldsTypes);
        } else if (root instanceof Map<?, ?> map) {
            for (var section : List.of("reflection", "jni")) {
                if (map.get(section) instanceof List<?> list) {
                    scanEntryList(list, outFqNames, outTypeMembers, outAllFieldsTypes);
                }
            }
        }
    }

    private static void scanEntryList(
            List<?> entries,
            Set<String> outFqNames,
            Map<String, Set<String>> outTypeMembers,
            Set<String> outAllFieldsTypes) {
        for (var item : entries) {
            if (!(item instanceof Map<?, ?> obj)) {
                continue;
            }
            var rawName = extractTypeName(obj);
            if (rawName == null) {
                continue;
            }
            var fqName = normalizeFqName(rawName);
            outFqNames.add(fqName);

            if (Objects.equals(obj.get("allDeclaredFields"), true)
                    || Objects.equals(obj.get("allPublicFields"), true)) {
                outAllFieldsTypes.add(fqName);
            }
            collectNamedItems(obj.get("methods"), fqName, outTypeMembers);
            collectNamedItems(obj.get("fields"), fqName, outTypeMembers);
        }
    }

    private static @Nullable String extractTypeName(Map<?, ?> obj) {
        var candidate = obj.get("name");
        if (candidate == null) {
            candidate = obj.get("type");
            if (candidate instanceof Map<?, ?> typeObj) {
                candidate = typeObj.get("name");
            }
        }
        if (!(candidate instanceof String s)) {
            return null;
        }
        var trimmed = s.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("[") || trimmed.indexOf('.') < 0) {
            return null;
        }
        return trimmed;
    }

    private static void collectNamedItems(
            @Nullable Object rawList, String fqName, Map<String, Set<String>> outTypeMembers) {
        if (!(rawList instanceof List<?> items)) {
            return;
        }
        for (var item : items) {
            if (item instanceof Map<?, ?> m && m.get("name") instanceof String name && !name.isBlank()) {
                outTypeMembers.computeIfAbsent(fqName, k -> new TreeSet<>()).add(name.trim());
            }
        }
    }

    private static String normalizeFqName(String raw) {
        return raw.indexOf('$') >= 0 ? raw.replace('$', '.') : raw;
    }

    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class JsonParser {
        private final String src;
        private int pos;

        @Nullable Object parseValue() {
            skipWs();
            if (pos >= src.length()) {
                return null;
            }
            return switch (src.charAt(pos)) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", true);
                case 'f' -> parseLiteral("false", false);
                case 'n' -> parseLiteral("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, @Nullable Object> parseObject() {
            pos++; // '{'
            var map = new TreeMap<String, @Nullable Object>();
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != '"') {
                    break;
                }
                var key = parseString();
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    break;
                }
                pos++; // ':'
                var val = parseValue();
                if (key != null) {
                    map.put(key, val);
                }
                skipWs();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == '}') {
                    pos++;
                    break;
                } else {
                    break;
                }
            }
            return map;
        }

        private List<@Nullable Object> parseArray() {
            pos++; // '['
            var list = new ArrayList<@Nullable Object>();
            skipWs();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == ']') {
                    pos++;
                    break;
                } else {
                    break;
                }
            }
            return list;
        }

        private @Nullable String parseString() {
            if (pos >= src.length() || src.charAt(pos) != '"') {
                return null;
            }
            pos++; // opening quote
            var sb = new StringBuilder();
            while (pos < src.length()) {
                var c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\' && pos < src.length()) {
                    var esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 <= src.length()) {
                                try {
                                    sb.append((char) Integer.parseInt(src.substring(pos, pos + 4), 16));
                                } catch (NumberFormatException ignored) {
                                    // Keep going on malformed unicode escapes.
                                }
                                pos += 4;
                            }
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private @Nullable Object parseLiteral(String literal, @Nullable Object value) {
            if (src.startsWith(literal, pos)) {
                pos += literal.length();
                return value;
            }
            pos = src.length();
            return null;
        }

        private @Nullable Object parseNumber() {
            var start = pos;
            while (pos < src.length()) {
                var c = src.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            if (pos == start) {
                pos++;
                return null;
            }
            return src.substring(start, pos);
        }

        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }
    }
}
