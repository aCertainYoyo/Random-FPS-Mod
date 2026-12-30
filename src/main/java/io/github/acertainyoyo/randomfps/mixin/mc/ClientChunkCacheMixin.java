package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.ClientChunkCacheExt;
import io.github.acertainyoyo.randomfps.access.ClientChunkCacheStorageExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Immediately evicts chunks outside render distance whenever the client chunk cache center
 * or view radius changes, bypassing vanilla's {@code inRange()} bug where old chunks fall out
 * of the ring buffer before {@code drop(ChunkPos)} can remove them.
 */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin implements ClientChunkCacheExt {
    @Shadow
    volatile ClientChunkCache.Storage storage;

    @Shadow
    @Final
    ClientLevel level;

    @Override
    public int randomfps$purgeOutOfRangeChunks(int centerX, int centerZ, int effectiveRenderDistance) {
        ClientChunkCache.Storage current = this.storage;
        if (current == null) {
            return 0;
        }
        int unloaded = ((ClientChunkCacheStorageExt) (Object) current)
                .randomfps$purgeOutside(centerX, centerZ, effectiveRenderDistance, this.level);
        if (unloaded > 0) {
            RandomFpsMod.getEngine().getStats().recordChunksUnloaded(unloaded);
        }
        RandomFpsMod.getEngine().getGrid().purgeOutsideChunkRadius(
                centerX, centerZ, ChunkDistancePolicy.computeClientStorageKeepRadius(effectiveRenderDistance)
        );
        return unloaded;
    }

    @Override
    public int randomfps$getViewCenterX() {
        ClientChunkCache.Storage current = this.storage;
        return current != null ? ((ClientChunkCacheStorageExt) (Object) current).randomfps$getViewCenterX() : 0;
    }

    @Override
    public int randomfps$getViewCenterZ() {
        ClientChunkCache.Storage current = this.storage;
        return current != null ? ((ClientChunkCacheStorageExt) (Object) current).randomfps$getViewCenterZ() : 0;
    }

    @Inject(method = "updateViewCenter", at = @At("TAIL"))
    private void randomfps$purgeOnViewCenterMove(int x, int z, CallbackInfo ci) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.instantChunkUnloading) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int effRD = mc.options != null ? mc.options.getEffectiveRenderDistance() : 12;
        this.randomfps$purgeOutOfRangeChunks(x, z, effRD);
    }

    @Inject(method = "updateViewRadius", at = @At("TAIL"))
    private void randomfps$purgeOnViewRadiusChange(int radius, CallbackInfo ci) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.instantChunkUnloading) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int effRD = mc.options != null ? Math.min(radius, mc.options.getEffectiveRenderDistance()) : radius;
        this.randomfps$purgeOutOfRangeChunks(this.randomfps$getViewCenterX(), this.randomfps$getViewCenterZ(), effRD);
    }
}
