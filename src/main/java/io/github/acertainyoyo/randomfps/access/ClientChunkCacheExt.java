package io.github.acertainyoyo.randomfps.access;

/**
 * Duck interface implemented on {@code ClientChunkCache} via {@code ClientChunkCacheMixin}.
 */
public interface ClientChunkCacheExt {
    /**
     * Immediately drops all client chunks strictly outside {@code effectiveRenderDistance + 1}
     * around {@code (centerX, centerZ)} and notifies Sodium's {@code ChunkTracker}.
     *
     * @return number of chunks evicted
     */
    int randomfps$purgeOutOfRangeChunks(int centerX, int centerZ, int effectiveRenderDistance);

    int randomfps$getViewCenterX();

    int randomfps$getViewCenterZ();
}
