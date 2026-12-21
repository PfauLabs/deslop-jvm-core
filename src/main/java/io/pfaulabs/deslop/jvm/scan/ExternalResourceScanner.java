package io.pfaulabs.deslop.jvm.scan;

import io.pfaulabs.deslop.jvm.internal.FrozenCollections;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet; // determinism: lookup only
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Scans non-primary JVM inputs (resources, {@code META-INF/services}, Spring
 * {@code spring.factories} / {@code *.imports}, XML/YAML/properties/JSON, GraphQL schemas, and
 * sibling JVM-language source directories) so reflective and cross-language references keep
 * declarations live.
 */
@UtilityClass
public final class ExternalResourceScanner {
    private static final long MAX_FILE_BYTES = 1024 * 1024;
    private static final Pattern FQCN_PATTERN =
            Pattern.compile("\\b([a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+(?:\\.[A-Z][A-Za-z0-9_$]*)+)\\b");
    private static final Pattern RESOURCE_CLASS_KEY_PATTERN = Pattern.compile(
            "(?i)\\b(?:main|main-class|class|className|implementation|entrypoint|bootstrapper|loader)\\b"
                    + "\\s*[:=]\\s*[\"']?([a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)*(?:\\.[A-Z][A-Za-z0-9_$]*)+)[\"']?");
    private static final Set<String> TEXT_RESOURCE_EXTS = Set.of(
            ".xml",
            ".yml",
            ".yaml",
            ".properties",
            ".json",
            ".conf",
            ".toml",
            ".txt",
            ".imports",
            ".factories",
            ".cfg",
            ".jsp",
            ".ftl",
            ".html");
    private static final Set<String> NATIVE_IMAGE_CONFIG_FILES =
            Set.of("jni-config.json", "reflect-config.json", "reachability-metadata.json");
    private static final Set<String> GRAPHQL_EXTS = Set.of(".graphql", ".graphqls", ".gql");
    private static final Set<String> ALL_OTHER_LANG_EXTS = Set.of(".java", ".kt", ".kts", ".groovy", ".scala");

    /** Sibling-language source extensions when Java is the primary analyzed language (used by jakiri). */
    public static final Set<String> JAVA_SIBLING_EXTENSIONS = Set.of(".kt", ".kts", ".groovy", ".scala");

    /** Sibling-language source extensions when Kotlin is the primary analyzed language (used by kotachi). */
    public static final Set<String> KOTLIN_SIBLING_EXTENSIONS = Set.of(".java", ".groovy", ".scala");

    /**
     * Aggregated external resource and sibling-source references with deterministic sorted collections.
     *
     * @param serviceProviders service interfaces and implementations from {@code META-INF/services/},
     *                         {@code META-INF/spring.factories}, and {@code META-INF/spring/*.imports}
     * @param resourceFqNames fully-qualified class names referenced in resources or sibling sources
     * @param otherLangIdentifiers code identifiers found outside comments in sibling-language sources
     * @param graphqlTypeFields GraphQL schema {@code typeName -> fieldNames} mappings
     * @param nativeImageMembers explicit member names ({@code fqName -> method/field names}) from
     *                           GraalVM Native Image metadata ({@code jni-config.json}, {@code reflect-config.json},
     *                           {@code reachability-metadata.json}) under {@code META-INF/native-image/}
     * @param nativeImageAllFieldsTypes types declaring {@code allDeclaredFields} or {@code allPublicFields}
     *                                  in Native Image metadata
     */
    public record ScanResult(
            Set<String> serviceProviders,
            Set<String> resourceFqNames,
            Set<String> otherLangIdentifiers,
            Map<String, Set<String>> graphqlTypeFields,
            Map<String, Set<String>> nativeImageMembers,
            Set<String> nativeImageAllFieldsTypes) {
        /** Backwards-compatible constructor without Native Image member metadata. */
        public ScanResult(
                Set<String> serviceProviders,
                Set<String> resourceFqNames,
                Set<String> otherLangIdentifiers,
                Map<String, Set<String>> graphqlTypeFields) {
            this(serviceProviders, resourceFqNames, otherLangIdentifiers, graphqlTypeFields, Map.of(), Set.of());
        }

        /** Canonical constructor normalizing collections to deterministic unmodifiable sorted views. */
        public ScanResult {
            serviceProviders = FrozenCollections.sortedSet(serviceProviders);
            resourceFqNames = FrozenCollections.sortedSet(resourceFqNames);
            otherLangIdentifiers = FrozenCollections.sortedSet(otherLangIdentifiers);
            graphqlTypeFields = FrozenCollections.nestedSortedSetMap(graphqlTypeFields);
            nativeImageMembers = FrozenCollections.nestedSortedSetMap(nativeImageMembers);
            nativeImageAllFieldsTypes = FrozenCollections.sortedSet(nativeImageAllFieldsTypes);
        }
    }

    /**
     * Scans resource directories and sibling-language source directories deterministically using
     * all known JVM sibling extensions. Prefer {@link #scan(Collection, Collection, Set)} with
     * {@link #JAVA_SIBLING_EXTENSIONS} or {@link #KOTLIN_SIBLING_EXTENSIONS} so a shared source
     * directory (such as {@code src/main/java} registered under {@code kotlin.srcDirs}) never
     * causes primary-language files to count as sibling-language references to themselves.
     *
     * @param resourceDirs resource directories to scan (may be {@code null} or empty)
     * @param otherSourceDirs sibling-language source directories to scan (may be {@code null} or empty)
     * @return immutable deterministic {@link ScanResult}
     */
    public static ScanResult scan(@Nullable Collection<Path> resourceDirs, @Nullable Collection<Path> otherSourceDirs) {
        return scan(resourceDirs, otherSourceDirs, ALL_OTHER_LANG_EXTS);
    }

    /**
     * Scans resource directories and sibling-language source directories deterministically,
     * scanning only files matching {@code otherLangExtensions} inside {@code otherSourceDirs}.
     *
     * @param resourceDirs resource directories to scan (may be {@code null} or empty)
     * @param otherSourceDirs sibling-language source directories to scan (may be {@code null} or empty)
     * @param otherLangExtensions filename extensions (case-insensitive, including leading dot) to treat as sibling-language sources
     * @return immutable deterministic {@link ScanResult}
     */
    public static ScanResult scan(
            @Nullable Collection<Path> resourceDirs,
            @Nullable Collection<Path> otherSourceDirs,
            @Nullable Set<String> otherLangExtensions) {
        var serviceProviders = new TreeSet<String>();
        var resourceFqNames = new TreeSet<String>();
        var otherLangIdentBuf = new HashSet<String>();
        var graphqlTypeFields = new TreeMap<String, Set<String>>();
        var nativeImageMembers = new TreeMap<String, Set<String>>();
        var nativeImageAllFieldsTypes = new TreeSet<String>();
        var siblingExts = normalizeExtensions(otherLangExtensions);

        for (var dir : normalizeSortedDirs(resourceDirs)) {
            scanResourceDir(
                    dir,
                    resourceFqNames,
                    serviceProviders,
                    graphqlTypeFields,
                    nativeImageMembers,
                    nativeImageAllFieldsTypes);
        }
        if (!siblingExts.isEmpty()) {
            for (var dir : normalizeSortedDirs(otherSourceDirs)) {
                scanOtherSourceDir(dir, siblingExts, otherLangIdentBuf, resourceFqNames);
            }
        }
        return new ScanResult(
                serviceProviders,
                resourceFqNames,
                otherLangIdentBuf,
                graphqlTypeFields,
                nativeImageMembers,
                nativeImageAllFieldsTypes);
    }

    /**
     * Extracts fully-qualified class names (at least two package segments plus an uppercase type
     * name) from arbitrary text or string literals into {@code out}, normalizing nested {@code $}
     * separators to {@code .}.
     *
     * @param text text or string literal to scan
     * @param out mutable destination set
     */
    public static void scanTextForFqNames(@Nullable String text, Set<String> out) {
        if (text == null || text.length() < 5) {
            return;
        }
        var dots = 0;
        var dotUpper = false;
        var len = text.length();
        for (var i = 0; i < len; i++) {
            if (text.charAt(i) == '.') {
                dots++;
                if (i + 1 < len) {
                    var next = text.charAt(i + 1);
                    if (next >= 'A' && next <= 'Z') {
                        dotUpper = true;
                    }
                }
                if (dots >= 2 && dotUpper) {
                    break;
                }
            }
        }
        if (dots < 2 || !dotUpper) {
            return;
        }
        var m = FQCN_PATTERN.matcher(text);
        while (m.find()) {
            out.add(normalizeFqName(m.group(1)));
        }
    }

    /**
     * Comment-aware scan of JVM-language source text (Java, Kotlin, Groovy, Scala) that adds code
     * and string-literal identifiers into {@code out} while skipping {@code //} line comments and
     * block comments ({@code /*} ... <code>*&#47;</code>).
     *
     * @param content source file text
     * @param out mutable destination set
     */
    public static void scanSourceFileIdentifiers(@Nullable String content, Set<String> out) {
        if (content == null || content.isEmpty()) {
            return;
        }
        var withoutComments = stripCommentsPreservingStrings(content);
        scanPlainIdentifiers(withoutComments, out);
    }

    private static Set<Path> normalizeSortedDirs(@Nullable Collection<Path> dirs) {
        if (dirs == null || dirs.isEmpty()) {
            return Set.of();
        }
        var sorted = new TreeSet<Path>();
        for (var dir : dirs) {
            sorted.add(dir.toAbsolutePath().normalize());
        }
        return Collections.unmodifiableSet(sorted);
    }

    private static Set<String> normalizeExtensions(@Nullable Set<String> extensions) {
        if (extensions == null || extensions.isEmpty()) {
            return Set.of();
        }
        var normalized = new TreeSet<String>();
        for (var ext : extensions) {
            if (!ext.isEmpty()) {
                normalized.add(ext.toLowerCase(Locale.ROOT));
            }
        }
        return Collections.unmodifiableSet(normalized);
    }

    private static List<Path> listRegularFiles(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException ignored) {
            return List.of();
        }
    }

    private static void scanResourceDir(
            Path dir,
            Set<String> fqNames,
            Set<String> serviceProviders,
            Map<String, Set<String>> graphqlTypeFields,
            Map<String, Set<String>> nativeImageMembers,
            Set<String> nativeImageAllFieldsTypes) {
        for (var file : listRegularFiles(dir)) {
            var fileName = file.getFileName().toString();
            var rel = dir.relativize(file).toString().replace('\\', '/');
            var isServiceFile = rel.startsWith("META-INF/services/");
            var isSpringRegistration = rel.equals("META-INF/spring.factories")
                    || (rel.startsWith("META-INF/spring/") && rel.endsWith(".imports"));
            var isNativeImageConfig = rel.startsWith("META-INF/native-image/")
                    && NATIVE_IMAGE_CONFIG_FILES.contains(fileName.toLowerCase(Locale.ROOT));
            var isGraphql = hasExtension(fileName, GRAPHQL_EXTS);
            if (!isServiceFile && !isSpringRegistration && !isGraphql && !hasExtension(fileName, TEXT_RESOURCE_EXTS)) {
                continue;
            }
            try {
                if (Files.size(file) > MAX_FILE_BYTES) {
                    continue;
                }
                var content = Files.readString(file, StandardCharsets.UTF_8);
                if (isGraphql) {
                    GraphqlSchemaScanner.scanContent(content, graphqlTypeFields);
                } else if (isServiceFile) {
                    scanServiceFile(rel, content, fqNames, serviceProviders);
                } else {
                    if (isNativeImageConfig) {
                        NativeImageMetadataScanner.scanContent(
                                content, fqNames, nativeImageMembers, nativeImageAllFieldsTypes);
                    }
                    scanTextResource(content, isSpringRegistration, fqNames, serviceProviders);
                }
            } catch (IOException ignored) {
                // Skip unreadable or non-UTF-8 binary resources.
            }
        }
    }

    private static void scanServiceFile(String rel, String content, Set<String> fqNames, Set<String> serviceProviders) {
        serviceProviders.add(normalizeFqName(rel.substring("META-INF/services/".length())));
        content.lines().forEach(line -> {
            var hash = line.indexOf('#');
            var clean = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (!clean.isEmpty()) {
                var normalized = normalizeFqName(clean);
                serviceProviders.add(normalized);
                fqNames.add(normalized);
            }
        });
    }

    private static void scanTextResource(
            String content, boolean isSpringRegistration, Set<String> fqNames, Set<String> serviceProviders) {
        extractPatternMatches(FQCN_PATTERN, content, isSpringRegistration, fqNames, serviceProviders);
        extractPatternMatches(RESOURCE_CLASS_KEY_PATTERN, content, isSpringRegistration, fqNames, serviceProviders);
    }

    private static void extractPatternMatches(
            Pattern pattern,
            String content,
            boolean isSpringRegistration,
            Set<String> fqNames,
            Set<String> serviceProviders) {
        var m = pattern.matcher(content);
        while (m.find()) {
            var name = normalizeFqName(m.group(1));
            fqNames.add(name);
            if (isSpringRegistration) {
                serviceProviders.add(name);
            }
        }
    }

    private static void scanOtherSourceDir(Path dir, Set<String> siblingExts, Set<String> idents, Set<String> fqNames) {
        for (var file : listRegularFiles(dir)) {
            if (!hasExtension(file.getFileName().toString(), siblingExts)) {
                continue;
            }
            try {
                if (Files.size(file) > MAX_FILE_BYTES) {
                    continue;
                }
                var content = Files.readString(file, StandardCharsets.UTF_8);
                var withoutComments = stripCommentsPreservingStrings(content);
                scanTextForFqNames(withoutComments, fqNames);
                scanPlainIdentifiers(withoutComments, idents);
            } catch (IOException ignored) {
                // Skip unreadable or non-UTF-8 files.
            }
        }
    }

    private static String stripCommentsPreservingStrings(String content) {
        var len = content.length();
        var sb = new StringBuilder(len);
        var i = 0;
        while (i < len) {
            var c = content.charAt(i);
            if (c == '/' && i + 1 < len) {
                var next = content.charAt(i + 1);
                if (next == '/') {
                    var nl = content.indexOf('\n', i + 2);
                    i = nl < 0 ? len : nl;
                    continue;
                }
                if (next == '*') {
                    var end = content.indexOf("*/", i + 2);
                    sb.append(' ');
                    i = end < 0 ? len : end + 2;
                    continue;
                }
            } else if (c == '"' && i + 2 < len && content.charAt(i + 1) == '"' && content.charAt(i + 2) == '"') {
                var end = tripleQuotedEnd(content, i);
                var after = Math.min(end + 3, len);
                sb.append(content, i, after);
                i = after;
                continue;
            } else if (c == '"' || c == '\'') {
                var end = quotedLiteralEnd(content, i);
                sb.append(content, i, end);
                i = end;
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static void scanPlainIdentifiers(String text, Set<String> out) {
        var i = 0;
        var end = text.length();
        while (i < end) {
            var c = text.charAt(i);
            if (Character.isJavaIdentifierStart(c)) {
                var tokenStart = i++;
                while (i < end && Character.isJavaIdentifierPart(text.charAt(i))) {
                    i++;
                }
                out.add(text.substring(tokenStart, i));
            } else if (Character.isJavaIdentifierPart(c)) {
                while (i < end && Character.isJavaIdentifierPart(text.charAt(i))) {
                    i++;
                }
            } else {
                i++;
            }
        }
    }

    private static int quotedLiteralEnd(String text, int start) {
        var quote = text.charAt(start);
        var len = text.length();
        var i = start + 1;
        while (i < len && text.charAt(i) != quote && text.charAt(i) != '\n') {
            i += text.charAt(i) == '\\' ? 2 : 1;
        }
        return Math.min(i + 1, len);
    }

    private static int tripleQuotedEnd(String text, int start) {
        var close = text.indexOf("\"\"\"", start + 3);
        return close < 0 ? text.length() : close;
    }

    private static String normalizeFqName(String raw) {
        return raw.indexOf('$') >= 0 ? raw.replace('$', '.') : raw;
    }

    private static boolean hasExtension(String filename, Set<String> exts) {
        var lower = filename.toLowerCase(Locale.ROOT);
        for (var ext : exts) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }
}
