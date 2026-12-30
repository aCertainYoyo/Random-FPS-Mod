package io.github.acertainyoyo.randomfps.occlusion;

/**
 * Pure-Java chunk distance eviction &amp; streaming budget policy used by Random FPS Mod v1.2.0
 * to deliver instant chunk loading and instant out-of-render-distance chunk unloading.
 */
public final class ChunkDistancePolicy {
    /**
     * Maximum chunks/tick requested by the client in {@code ChunkBatchSizeCalculator}
     * (matches vanilla {@code PlayerChunkSender.MAX_CHUNKS_PER_TICK}).
     */
    public static final float CLIENT_BATCH_DESIRED_CHUNKS_PER_TICK = 64.0f;

    /**
     * Unthrottled singleplayer integrated-server chunk batch quota and desired rate.
     */
    public static final float SINGLEPLAYER_DESIRED_CHUNKS_PER_TICK = 256.0f;
    public static final int SINGLEPLAYER_MAX_UNACKED_BATCHES = 64;

    /**
     * Max pending server unload callbacks drained immediately at the end of each server tick.
     */
    public static final int SERVER_UNLOAD_DRAIN_PER_TICK = 512;

    /**
     * Estimated upload duration budget (500 ms) when instant chunk loading is active so
     * Sodium's conservative estimator never stalls task submission mid-load.
     */
    public static final long INSTANT_UPLOAD_DURATION_BUDGET_NANOS = 500_000_000L;

    /**
     * Minimum staging upload size budget (128 MiB) when instant chunk loading is active.
     */
    public static final long INSTANT_UPLOAD_SIZE_BUDGET_BYTES = 128L * 1024L * 1024L;

    /**
     * Minimum per-worker-thread lookahead (500 ms) when instant chunk loading is active.
     */
    public static final long INSTANT_WORKER_LOOKAHEAD_NANOS = 500_000_000L;

    private static final long FAST_WORKER_LOOKAHEAD_NANOS = 25_000_000L;
    private static final long FAST_UPLOAD_DURATION_CAP_NANOS = 50_000_000L;

    private ChunkDistancePolicy() {
    }

    /**
     * Returns the exact Chebyshev chunk radius kept in {@code ClientChunkCache}.
     *
     * <p>Keeping {@code max(2, effectiveRenderDistance) + 1} provides the 1-chunk lighting and
     * meshing border required by Sodium's {@code ChunkTracker} 3x3 readiness check so every chunk
     * within {@code effectiveRenderDistance} renders cleanly, while every chunk strictly beyond
     * {@code effectiveRenderDistance} is unloaded from GPU VRAM and every chunk beyond
     * {@code effectiveRenderDistance + 1} is immediately evicted from client memory.
     */
    public static int computeClientStorageKeepRadius(int effectiveRenderDistance) {
        return Math.max(2, effectiveRenderDistance) + 1;
    }

    /**
     * Returns {@code true} if the chunk at {@code (chunkX, chunkZ)} is strictly outside the
     * client's active keep radius centered at {@code (centerX, centerZ)} and should be evicted
     * immediately.
     */
    public static boolean shouldEvictClientChunk(
            int chunkX,
            int chunkZ,
            int centerX,
            int centerZ,
            int effectiveRenderDistance
    ) {
        int keepRadius = computeClientStorageKeepRadius(effectiveRenderDistance);
        int dx = Math.abs(chunkX - centerX);
        int dz = Math.abs(chunkZ - centerZ);
        return Math.max(dx, dz) > keepRadius;
    }

    /**
     * Computes Sodium's per-frame chunk upload duration budget (in nanoseconds).
     */
    public static long computeUploadDurationBudgetNanos(
            long baseBudgetNanos,
            boolean fastChunkLoading,
            boolean instantChunkLoading,
            int speedBoost
    ) {
        if (!fastChunkLoading) {
            return baseBudgetNanos;
        }
        if (instantChunkLoading) {
            return Math.max(baseBudgetNanos, INSTANT_UPLOAD_DURATION_BUDGET_NANOS);
        }
        if (speedBoost <= 1) {
            return baseBudgetNanos;
        }
        long scaled = (baseBudgetNanos * (2L + speedBoost)) / 3L;
        return Math.min(scaled, FAST_UPLOAD_DURATION_CAP_NANOS);
    }

    /**
     * Computes Sodium's per-frame chunk upload size budget (in bytes).
     */
    public static long computeUploadSizeBudgetBytes(
            long baseSizeBytes,
            boolean fastChunkLoading,
            boolean instantChunkLoading
    ) {
        if (!fastChunkLoading || !instantChunkLoading) {
            return baseSizeBytes;
        }
        return Math.max(baseSizeBytes * 4L, INSTANT_UPLOAD_SIZE_BUDGET_BYTES);
    }

    /**
     * Computes the per-worker lookahead duration passed to Sodium's
     * {@code ChunkBuilder.getTotalRemainingDuration(long)}.
     */
    public static long computeWorkerLookaheadNanos(
            long frameDurationNanos,
            boolean fastChunkLoading,
            boolean instantChunkLoading,
            int speedBoost
    ) {
        if (!fastChunkLoading) {
            return frameDurationNanos;
        }
        if (instantChunkLoading) {
            long effectiveBoost = Math.max(speedBoost, 4);
            long multiplied = frameDurationNanos > 0L ? frameDurationNanos * effectiveBoost * 8L : 0L;
            return Math.max(multiplied, INSTANT_WORKER_LOOKAHEAD_NANOS);
        }
        if (speedBoost <= 1) {
            return frameDurationNanos;
        }
        return Math.max(frameDurationNanos * (long) speedBoost, FAST_WORKER_LOOKAHEAD_NANOS);
    }
}
