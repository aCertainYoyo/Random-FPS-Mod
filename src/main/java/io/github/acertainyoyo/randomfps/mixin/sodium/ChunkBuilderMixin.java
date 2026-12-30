package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Accelerates Sodium's multi-threaded chunk compilation pipeline:
 * <ol>
 *   <li>Scales automatic worker thread count higher on modern CPUs while leaving 2 cores free
 *       for the render thread and integrated server (only applies when Sodium's Chunk Builder
 *       Threads setting is left on Auto).</li>
 *   <li>Raises worker thread priority (3 -&gt; 5 when Instant Chunk Loading is active) so the OS
 *       doesn't starve chunk meshing during rapid movement.</li>
 *   <li>Expands {@code getTotalRemainingDuration} queue lookahead so worker threads stay 100%
 *       saturated across every frame while chunks are loading.</li>
 * </ol>
 */
@Mixin(value = ChunkBuilder.class, remap = false)
public abstract class ChunkBuilderMixin {
    @Inject(method = "getOptimalThreadCount", at = @At("HEAD"), cancellable = true)
    private static void randomfps$boostOptimalThreadCount(CallbackInfoReturnable<Integer> cir) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.fastChunkLoading) {
            return;
        }
        int cores = Runtime.getRuntime().availableProcessors();
        // Keep at least 2 logical cores free for render + game/server threads, cap at 16 workers
        int optimal = Math.clamp(Math.max(cores - 2, (cores * 3) / 4), 2, 16);
        cir.setReturnValue(optimal);
    }

    @Redirect(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/lang/Thread;setPriority(I)V"
            )
    )
    private void randomfps$raiseWorkerPriority(Thread thread, int priority) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        int targetPriority = priority;
        if (cfg.enabled && cfg.fastChunkLoading) {
            targetPriority = cfg.instantChunkLoading
                    ? Math.max(priority, Thread.NORM_PRIORITY)
                    : Math.max(priority, Thread.NORM_PRIORITY - 1);
        }
        thread.setPriority(targetPriority);
    }

    @ModifyVariable(method = "getTotalRemainingDuration", at = @At("HEAD"), argsOnly = true)
    private long randomfps$expandWorkerQueueLookahead(long frameDuration) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled) {
            return frameDuration;
        }
        return ChunkDistancePolicy.computeWorkerLookaheadNanos(
                frameDuration, cfg.fastChunkLoading, cfg.instantChunkLoading, cfg.chunkLoadSpeedBoost
        );
    }
}
