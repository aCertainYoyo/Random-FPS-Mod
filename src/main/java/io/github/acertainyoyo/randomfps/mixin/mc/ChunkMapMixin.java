package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;
import java.util.function.BooleanSupplier;

/**
 * Aggressively drains {@code ChunkMap.unloadQueue} on singleplayer integrated servers so
 * out-of-render-distance server chunks unload immediately instead of backing up to vanilla's
 * 2,000-chunk queue ceiling.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    @Shadow
    @Final
    private Queue<Runnable> unloadQueue;

    @Inject(method = "processUnloads", at = @At("TAIL"))
    private void randomfps$drainUnloadQueueImmediately(BooleanSupplier hasMoreTime, CallbackInfo ci) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.instantChunkUnloading) {
            return;
        }
        int drained = 0;
        Runnable task;
        while (drained < ChunkDistancePolicy.SERVER_UNLOAD_DRAIN_PER_TICK
                && (task = this.unloadQueue.poll()) != null) {
            task.run();
            drained++;
        }
    }
}
