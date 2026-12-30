package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import net.minecraft.client.multiplayer.ChunkBatchSizeCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Eliminates vanilla's slow {@code 3.5 chunks/tick} initial ramp-up in
 * {@link ChunkBatchSizeCalculator} by requesting the full protocol maximum
 * ({@code 64 chunks/tick}) immediately when Instant Chunk Loading is active.
 */
@Mixin(ChunkBatchSizeCalculator.class)
public abstract class ChunkBatchSizeCalculatorMixin {
    @Inject(method = "getDesiredChunksPerTick", at = @At("HEAD"), cancellable = true)
    private void randomfps$maximizeDesiredChunkBatchRate(CallbackInfoReturnable<Float> cir) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (cfg.enabled && cfg.fastChunkLoading && cfg.instantChunkLoading) {
            cir.setReturnValue(ChunkDistancePolicy.CLIENT_BATCH_DESIRED_CHUNKS_PER_TICK);
        }
    }
}
