package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Deque;

/**
 * Drains {@code ClientLevel.lightUpdateQueue} immediately on the current frame instead of
 * vanilla's {@code max(10, size / 10)} exponential trickle, which otherwise delays Sodium's
 * {@code ChunkTracker} 3x3 lighting readiness by 20-40 frames per chunk burst.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Shadow
    @Final
    private Deque<Runnable> lightUpdateQueue;

    @Inject(method = "pollLightUpdates", at = @At("HEAD"), cancellable = true)
    private void randomfps$drainLightUpdatesImmediately(CallbackInfo ci) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.fastChunkLoading || !cfg.instantChunkLoading) {
            return;
        }
        Runnable task;
        while ((task = this.lightUpdateQueue.poll()) != null) {
            task.run();
        }
        ci.cancel();
    }
}
