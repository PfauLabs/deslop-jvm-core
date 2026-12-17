package io.pfaulabs.deslop.jvm.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeSet;

/**
 * Immutable, deterministic subset of library models consumed during semantic extraction for
 * {@code blocking-in-async} and {@code time-in-test}.
 *
 * <p>Changes to {@link SemanticModels} alter {@link #fingerprint()}, which can be folded into
 * per-unit extraction cache keys so edits to non-semantic model sections do not invalidate caches.
 *
 * @param blockingCalls blocking call patterns ({@code owner#method} or {@code owner#prefix*})
 * @param nonBlockingCalls explicit non-blocking overrides
 * @param reactiveTypes reactive return type FQCNs / wildcards
 * @param asyncCallbackOwners async callback owner FQCNs / wildcards
 * @param asyncHandlerSupertypes async handler supertype FQCNs / wildcards
 * @param blockingOffloadMethods method names that offload work to a blocking pool
 * @param blockingSchedulerMethods method names that switch reactive/coroutine schedulers
 * @param blockingSchedulerTokens scheduler token names representing blocking thread pools
 * @param wallClocks wall-clock types or {@code owner#method} specs
 * @param sleepCalls sleep/delay {@code owner#method} specs
 */
public record SemanticModels(
        Set<String> blockingCalls,
        Set<String> nonBlockingCalls,
        Set<String> reactiveTypes,
        Set<String> asyncCallbackOwners,
        Set<String> asyncHandlerSupertypes,
        Set<String> blockingOffloadMethods,
        Set<String> blockingSchedulerMethods,
        Set<String> blockingSchedulerTokens,
        Set<String> wallClocks,
        Set<String> sleepCalls
) {
    /** Empty semantic models instance. */
    public static final SemanticModels EMPTY = new SemanticModels(
            Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of()
    );

    /** Canonical constructor normalizing every set to an unmodifiable sorted {@link TreeSet}. */
    public SemanticModels {
        blockingCalls = sortedSet(blockingCalls);
        nonBlockingCalls = sortedSet(nonBlockingCalls);
        reactiveTypes = sortedSet(reactiveTypes);
        asyncCallbackOwners = sortedSet(asyncCallbackOwners);
        asyncHandlerSupertypes = sortedSet(asyncHandlerSupertypes);
        blockingOffloadMethods = sortedSet(blockingOffloadMethods);
        blockingSchedulerMethods = sortedSet(blockingSchedulerMethods);
        blockingSchedulerTokens = sortedSet(blockingSchedulerTokens);
        wallClocks = sortedSet(wallClocks);
        sleepCalls = sortedSet(sleepCalls);
    }

    /**
     * Computes a deterministic lowercase SHA-256 hex digest over all semantic model entries.
     *
     * @return 64-character SHA-256 hex fingerprint
     */
    public String fingerprint() {
        try {
            var md = MessageDigest.getInstance("SHA-256");
            feed(md, "blockingCalls", blockingCalls);
            feed(md, "nonBlockingCalls", nonBlockingCalls);
            feed(md, "reactiveTypes", reactiveTypes);
            feed(md, "asyncCallbackOwners", asyncCallbackOwners);
            feed(md, "asyncHandlerSupertypes", asyncHandlerSupertypes);
            feed(md, "blockingOffloadMethods", blockingOffloadMethods);
            feed(md, "blockingSchedulerMethods", blockingSchedulerMethods);
            feed(md, "blockingSchedulerTokens", blockingSchedulerTokens);
            feed(md, "wallClocks", wallClocks);
            feed(md, "sleepCalls", sleepCalls);
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void feed(MessageDigest md, String label, Set<String> items) {
        md.update(label.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
        for (var item : items) {
            md.update(item.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
        }
        md.update((byte) 1);
    }

    private static Set<String> sortedSet(Set<String> in) {
        if (in == null || in.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new TreeSet<>(in));
    }
}
