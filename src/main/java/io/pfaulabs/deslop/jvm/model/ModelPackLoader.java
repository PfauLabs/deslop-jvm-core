package io.pfaulabs.deslop.jvm.model;

import io.pfaulabs.deslop.jvm.toml.TomlReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.PatternSyntaxException;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Loads built-in {@code models/*.toml} packs, resolves user-supplied model file specs/globs, and
 * parses TOML model files into {@link ParsedPack} instances.
 */
@UtilityClass
final class ModelPackLoader {
    private static final String MODELS_RESOURCE_PREFIX = "/io/pfaulabs/deslop/jvm/models/";
    private static final String INDEX_RESOURCE = MODELS_RESOURCE_PREFIX + "index.txt";
    private static final Set<String> SKIPPED_WALK_DIRS = Set.of(".git", "build", ".gradle", "node_modules");

    private static volatile @Nullable Map<String, ParsedPack> cachedBuiltinPacks;

    record ParsedPack(
            @Nullable String name,
            Set<String> artifacts,
            Set<String> jarPrefixes,
            Map<String, Map<String, Set<String>>> lists,
            Map<String, Boolean> flags) {
        boolean hasAnyRules() {
            for (var section : lists.values()) {
                for (var vals : section.values()) {
                    if (!vals.isEmpty()) {
                        return true;
                    }
                }
            }
            return flags.values().stream().anyMatch(Boolean::booleanValue);
        }
    }

    static String normalizePackName(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static Map<String, ParsedPack> loadBuiltinPacks() {
        var cached = cachedBuiltinPacks;
        if (cached != null) {
            return cached;
        }
        var indexText = readResource(INDEX_RESOURCE);
        var packs = new TreeMap<String, ParsedPack>();
        for (var rawLine : indexText.lines().toList()) {
            var fileName = rawLine.trim();
            if (fileName.isEmpty()) {
                continue;
            }
            var toml = readResource(MODELS_RESOURCE_PREFIX + fileName);
            var pack = parseModelFile(toml, "built-in model `" + fileName + "`");
            if (pack.name() == null || pack.name().isEmpty()) {
                throw new ModelException("built-in model `" + fileName + "` must declare `[library]` with `name`");
            }
            if (!pack.hasAnyRules()) {
                throw new ModelException("built-in model `" + fileName + "` has no rules");
            }
            var normalized = normalizePackName(pack.name());
            if (packs.putIfAbsent(normalized, pack) != null) {
                throw new ModelException(
                        "duplicate built-in model pack name `" + normalized + "` in `" + fileName + "`");
            }
        }
        if (packs.isEmpty()) {
            throw new ModelException("no built-in library models found in " + INDEX_RESOURCE);
        }
        var unmodifiable = Collections.unmodifiableMap(packs);
        cachedBuiltinPacks = unmodifiable;
        return unmodifiable;
    }

    static String readUtf8(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ModelException("cannot read model file `" + file + "`: " + e.getMessage(), e);
        }
    }

    static List<Path> resolveModelFiles(@Nullable Path projectRoot, String spec) {
        if (spec == null || spec.isBlank()) {
            throw new ModelException("empty path in models.files");
        }
        var firstGlob = firstGlobIndex(spec);
        if (firstGlob < 0) {
            final Path rawPath;
            try {
                rawPath = Path.of(spec);
            } catch (InvalidPathException e) {
                throw new ModelException("invalid model file path `" + spec + "`: " + e.getMessage(), e);
            }
            var resolved = rawPath.isAbsolute() || projectRoot == null
                    ? rawPath.toAbsolutePath().normalize()
                    : projectRoot.resolve(rawPath).toAbsolutePath().normalize();
            if (!Files.isRegularFile(resolved)) {
                throw new ModelException("cannot read model file `" + resolved + "`: file does not exist");
            }
            return List.of(resolved);
        }

        var normalizedSpec = spec.replace('\\', '/');
        final Path root;
        final String relativeGlob;
        if (isAbsolutePattern(normalizedSpec)) {
            var lastSlash = normalizedSpec.lastIndexOf('/', firstGlob);
            if (lastSlash <= 0 || (lastSlash == 2 && normalizedSpec.charAt(1) == ':')) {
                throw new ModelException("model file pattern `" + spec + "` cannot glob from filesystem root");
            }
            var rootPrefix = normalizedSpec.substring(0, lastSlash);
            try {
                root = Path.of(rootPrefix).toAbsolutePath().normalize();
            } catch (InvalidPathException e) {
                throw new ModelException("invalid model file pattern `" + spec + "`: " + e.getMessage(), e);
            }
            if (root.getParent() == null) {
                throw new ModelException("model file pattern `" + spec + "` cannot glob from filesystem root");
            }
            relativeGlob = normalizedSpec.substring(lastSlash + 1);
        } else {
            root = (projectRoot != null ? projectRoot : Path.of("."))
                    .toAbsolutePath()
                    .normalize();
            relativeGlob = normalizedSpec;
        }

        final PathMatcher matcher;
        try {
            matcher = FileSystems.getDefault().getPathMatcher("glob:" + relativeGlob);
        } catch (PatternSyntaxException | InvalidPathException e) {
            throw new ModelException("invalid model file pattern `" + spec + "`: " + e.getMessage(), e);
        }
        if (!Files.isDirectory(root)) {
            throw new ModelException("model file pattern `" + spec + "` matched no files under " + root);
        }

        var matches = new ArrayList<Path>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root)) {
                        var name = dir.getFileName();
                        if (name != null && SKIPPED_WALK_DIRS.contains(name.toString())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && matcher.matches(root.relativize(file))) {
                        matches.add(file.toAbsolutePath().normalize());
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new ModelException("cannot scan model files `" + spec + "`: " + e.getMessage(), e);
        }
        matches.sort(Path::compareTo);
        if (matches.isEmpty()) {
            throw new ModelException("model file pattern `" + spec + "` matched no files under " + root);
        }
        return List.copyOf(matches);
    }

    static ParsedPack parseModelFile(String text, String source) {
        String name = null;
        var artifacts = new TreeSet<String>();
        var jarPrefixes = new TreeSet<String>();
        var lists = new TreeMap<String, Map<String, Set<String>>>();
        var flags = new TreeMap<String, Boolean>();

        for (var entry : TomlReader.readEntries(text, source)) {
            var table = entry.table();
            var key = entry.key();
            if (table.isEmpty()) {
                throw new ModelException(source + ":" + entry.line() + ": unexpected top-level key `" + key
                        + "` in model file (expected a `[section]` header)");
            }
            if ("library".equals(table)) {
                switch (key) {
                    case "name" -> name = TomlReader.parseString(entry.rawValue(), source, entry.line());
                    case "artifacts" ->
                        artifacts.addAll(TomlReader.parseStringList(entry.rawValue(), source, entry.line()));
                    case "jar_prefixes" ->
                        jarPrefixes.addAll(TomlReader.parseStringList(entry.rawValue(), source, entry.line()));
                    default ->
                        throw new ModelException(
                                source + ":" + entry.line() + ": unknown key `" + key + "` in `[library]`");
                }
                continue;
            }
            if (!ModelSchema.isKnownModelSection(table)) {
                throw new ModelException(source + ":" + entry.line() + ": unknown model section `[" + table + "]`");
            }
            if (ModelSchema.isKnownBoolKey(table, key)) {
                flags.put(table + "." + key, TomlReader.parseBool(entry.rawValue(), source, entry.line()));
            } else if (ModelSchema.isKnownListKey(table, key)) {
                var vals = TomlReader.parseStringList(entry.rawValue(), source, entry.line());
                lists.computeIfAbsent(table, k -> new TreeMap<>())
                        .computeIfAbsent(key, k -> new TreeSet<>())
                        .addAll(vals);
            } else {
                throw new ModelException(
                        source + ":" + entry.line() + ": unknown key `" + key + "` in `[" + table + "]`");
            }
        }
        return new ParsedPack(name, artifacts, jarPrefixes, lists, flags);
    }

    private static String readResource(String path) {
        try (var in = ModelPackLoader.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new ModelException("missing bundled resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ModelException("cannot read bundled resource " + path + ": " + e.getMessage(), e);
        }
    }

    private static int firstGlobIndex(String spec) {
        for (var i = 0; i < spec.length(); i++) {
            var c = spec.charAt(i);
            if (c == '*' || c == '?' || c == '[' || c == '{') {
                return i;
            }
        }
        return -1;
    }

    private static boolean isAbsolutePattern(String normalizedSpec) {
        return normalizedSpec.startsWith("/")
                || (normalizedSpec.length() >= 3
                        && Character.isLetter(normalizedSpec.charAt(0))
                        && normalizedSpec.charAt(1) == ':'
                        && normalizedSpec.charAt(2) == '/');
    }
}
