package io.github.acertainyoyo.randomfps.access;

import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Duck interface implemented on {@code ClientChunkCache.Storage} via {@code ClientChunkCacheStorageMixin}.
 */
public interface ClientChunkCacheStorageExt {
    int randomfps$getViewCenterX();

    int randomfps$getViewCenterZ();

    int randomfps$purgeOutside(int centerX, int centerZ, int effectiveRenderDistance, ClientLevel level);
}
