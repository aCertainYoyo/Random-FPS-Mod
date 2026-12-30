package io.github.acertainyoyo.randomfps.mixin.sodium;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.ClientChunkCacheExt;
import io.github.acertainyoyo.randomfps.access.RenderSectionManagerExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.SortedSet;

@Mixin(value = SodiumWorldRenderer.class, remap = false)
public abstract class SodiumWorldRendererMixin {
    @Shadow
    @Final
    private Minecraft client;

    @Shadow
    private ClientLevel level;

    @Shadow
    private RenderSectionManager renderSectionManager;

    @Unique
    private int randomfps$lastPurgeChunkX = Integer.MIN_VALUE;

    @Unique
    private int randomfps$lastPurgeChunkZ = Integer.MIN_VALUE;

    @Unique
    private int randomfps$lastPurgeRenderDistance = -1;

    @Shadow
    protected abstract void extractBlockEntity(
            BlockEntity blockEntity,
            PoseStack poseStack,
            Camera camera,
            float tickDelta,
            Long2ObjectMap<SortedSet<BlockDestructionProgress>> blockBreakingProgressions,
            LevelRenderState renderState
    );

    @Inject(method = "setupTerrain", at = @At("HEAD"))
    private void randomfps$onSetupTerrain(
            Camera camera,
            Viewport viewport,
            FogParameters fogParameters,
            boolean spectator,
            boolean updateChunksImmediately,
            ChunkRenderMatrices matrices,
            CallbackInfo ci
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();
        Vec3 pos = camera.position();
        boolean isSpectator = this.client.player != null && this.client.player.isSpectator();

        int sx = ((int) Math.floor(pos.x)) >> 4;
        int sy = ((int) Math.floor(pos.y)) >> 4;
        int sz = ((int) Math.floor(pos.z)) >> 4;

        if (cfg.enabled && cfg.instantChunkUnloading && this.level != null && this.client.options != null) {
            int effRD = this.client.options.getEffectiveRenderDistance();
            boolean singleplayer = this.client.hasSingleplayerServer();
            boolean chunkMoved = sx != this.randomfps$lastPurgeChunkX || sz != this.randomfps$lastPurgeChunkZ;
            boolean rdShrank = this.randomfps$lastPurgeRenderDistance >= 0 && effRD < this.randomfps$lastPurgeRenderDistance;

            if (rdShrank || (singleplayer && chunkMoved)) {
                ClientChunkCacheExt cacheExt = (ClientChunkCacheExt) (Object) this.level.getChunkSource();
                int centerX = singleplayer ? sx : cacheExt.randomfps$getViewCenterX();
                int centerZ = singleplayer ? sz : cacheExt.randomfps$getViewCenterZ();
                cacheExt.randomfps$purgeOutOfRangeChunks(centerX, centerZ, effRD);
            }
            this.randomfps$lastPurgeChunkX = sx;
            this.randomfps$lastPurgeChunkZ = sz;
            this.randomfps$lastPurgeRenderDistance = effRD;
        }

        if (cfg.enabled && this.renderSectionManager != null) {
            if (!engine.isCameraInitialized()
                    || sx != engine.getCamSectionX()
                    || sy != engine.getCamSectionY()
                    || sz != engine.getCamSectionZ()) {
                ((RenderSectionManagerExt) (Object) this.renderSectionManager)
                        .randomfps$ensureCameraNeighborhoodScanned(sx, sy, sz);
            }
        }

        boolean cavityChanged = engine.beginFrame(pos.x, pos.y, pos.z, isSpectator, cfg);
        engine.consumeCameraSectionChanged();
        if (cavityChanged && this.renderSectionManager != null) {
            this.renderSectionManager.markGraphDirty();
        }
    }

    @Inject(method = "unloadLevel", at = @At("HEAD"))
    private void randomfps$onUnloadLevel(CallbackInfo ci) {
        this.randomfps$lastPurgeChunkX = Integer.MIN_VALUE;
        this.randomfps$lastPurgeChunkZ = Integer.MIN_VALUE;
        this.randomfps$lastPurgeRenderDistance = -1;
        RandomFpsMod.getEngine().resetWorld();
    }

    /**
     * Culls only non-global (culled) block entities (ordinal = 0 in {@code extractBlockEntities}),
     * leaving global off-screen block entities (ordinal = 1, e.g. beacon beams) unculled.
     */
    @Redirect(
            method = "extractBlockEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer;extractBlockEntity(Lnet/minecraft/world/level/block/entity/BlockEntity;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;FLit/unimi/dsi/fastutil/longs/Long2ObjectMap;Lnet/minecraft/client/renderer/state/LevelRenderState;)V",
                    ordinal = 0,
                    remap = true
            )
    )
    private void randomfps$cullHiddenBlockEntity(
            SodiumWorldRenderer instance,
            BlockEntity blockEntity,
            PoseStack poseStack,
            Camera camera,
            float tickDelta,
            Long2ObjectMap<SortedSet<BlockDestructionProgress>> blockBreakingProgressions,
            LevelRenderState renderState
    ) {
        if (blockEntity != null) {
            BlockPos pos = blockEntity.getBlockPos();
            if (!RandomFpsMod.getEngine().isBlockEntityVisible(
                    pos.getX(), pos.getY(), pos.getZ(), RandomFpsMod.getConfig())) {
                return;
            }
        }
        this.extractBlockEntity(blockEntity, poseStack, camera, tickDelta, blockBreakingProgressions, renderState);
    }

    @Inject(method = "getDebugStrings", at = @At("RETURN"), cancellable = true)
    private void randomfps$appendDebugStrings(boolean detailed, CallbackInfoReturnable<Collection<String>> cir) {
        Collection<String> original = cir.getReturnValue();
        List<String> extended = original != null ? new ArrayList<>(original) : new ArrayList<>(1);
        extended.add(RandomFpsMod.getEngine().getStats().formatF3Line(RandomFpsMod.getConfig().enabled));
        cir.setReturnValue(extended);
    }
}
