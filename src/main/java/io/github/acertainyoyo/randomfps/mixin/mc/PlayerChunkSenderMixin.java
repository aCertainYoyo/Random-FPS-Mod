package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fixes vanilla's singleplayer integrated-server chunk-sending stall where sending a large
 * initial burst drives {@code batchQuota} deeply negative (e.g. {@code -200}), halting all
 * chunk delivery for 2+ seconds while quota slowly recovers at {@code 9 chunks/tick}.
 *
 * <p>Strictly guarded by {@code this.memoryConnection} so remote multiplayer connections are
 * never modified.
 */
@Mixin(PlayerChunkSender.class)
public abstract class PlayerChunkSenderMixin {
    @Shadow
    @Final
    private boolean memoryConnection;

    @Shadow
    private float desiredChunksPerTick;

    @Shadow
    private float batchQuota;

    @Shadow
    private int maxUnacknowledgedBatches;

    @Inject(method = "sendNextChunks", at = @At("HEAD"))
    private void randomfps$unthrottleLocalMemoryChunkDelivery(ServerPlayer player, CallbackInfo ci) {
        if (!this.memoryConnection) {
            return;
        }
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.fastChunkLoading || !cfg.instantChunkLoading) {
            return;
        }
        if (this.desiredChunksPerTick < ChunkDistancePolicy.SINGLEPLAYER_DESIRED_CHUNKS_PER_TICK) {
            this.desiredChunksPerTick = ChunkDistancePolicy.SINGLEPLAYER_DESIRED_CHUNKS_PER_TICK;
        }
        if (this.batchQuota < ChunkDistancePolicy.SINGLEPLAYER_DESIRED_CHUNKS_PER_TICK) {
            this.batchQuota = ChunkDistancePolicy.SINGLEPLAYER_DESIRED_CHUNKS_PER_TICK;
        }
        if (this.maxUnacknowledgedBatches < ChunkDistancePolicy.SINGLEPLAYER_MAX_UNACKED_BATCHES) {
            this.maxUnacknowledgedBatches = ChunkDistancePolicy.SINGLEPLAYER_MAX_UNACKED_BATCHES;
        }
    }
}
