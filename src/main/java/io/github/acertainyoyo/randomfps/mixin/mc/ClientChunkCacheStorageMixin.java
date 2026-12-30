package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.access.ClientChunkCacheStorageExt;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkStatus;
import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTracker;
import net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTrackerHolder;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Direct ring-buffer sweep for {@link ClientChunkCache.Storage} so out-of-render-distance
 * chunks are evicted immediately (releasing entities, block entities, light data, and Sodium
 * GPU sections via {@link ChunkTracker}) even if {@code inRange()} has already shifted past them.
 */
@Mixin(ClientChunkCache.Storage.class)
public abstract class ClientChunkCacheStorageMixin implements ClientChunkCacheStorageExt {
    @Shadow
    @Final
    private AtomicReferenceArray<LevelChunk> chunks;

    @Shadow
    private volatile int viewCenterX;

    @Shadow
    private volatile int viewCenterZ;

    @Shadow
    protected abstract void drop(int index, LevelChunk chunk);

    @Override
    public int randomfps$getViewCenterX() {
        return this.viewCenterX;
    }

    @Override
    public int randomfps$getViewCenterZ() {
        return this.viewCenterZ;
    }

    @Override
    public int randomfps$purgeOutside(int centerX, int centerZ, int effectiveRenderDistance, ClientLevel level) {
        int unloaded = 0;
        ChunkTracker tracker = level != null ? ChunkTrackerHolder.get(level) : null;
        int len = this.chunks.length();
        for (int i = 0; i < len; i++) {
            LevelChunk chunk = this.chunks.get(i);
            if (chunk == null) {
                continue;
            }
            ChunkPos pos = chunk.getPos();
            int cx = pos.x();
            int cz = pos.z();
            if (ChunkDistancePolicy.shouldEvictClientChunk(cx, cz, centerX, centerZ, effectiveRenderDistance)) {
                this.drop(i, chunk);
                if (tracker != null) {
                    tracker.onChunkStatusRemoved(cx, cz, ChunkStatus.FLAG_ALL);
                }
                unloaded++;
            }
        }
        return unloaded;
    }
}
