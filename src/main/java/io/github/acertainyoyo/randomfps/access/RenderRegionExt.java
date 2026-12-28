package io.github.acertainyoyo.randomfps.access;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;

/**
 * Duck interface implemented on Sodium's {@code RenderRegion} via {@code RenderRegionMixin}.
 */
public interface RenderRegionExt {
    RenderSection randomfps$getSection(int localIndex);

    /**
     * Updates the region's cached clamped camera block coordinates and returns {@code true}
     * if they changed (requiring cached {@code MultiDrawBatch} invalidation for tight per-facing
     * face culling).
     */
    boolean randomfps$updateClampedCameraBlock(int camBlockX, int camBlockY, int camBlockZ);

    void randomfps$resetClampedCameraBlock();

    void randomfps$clearCachedBatches();
}
