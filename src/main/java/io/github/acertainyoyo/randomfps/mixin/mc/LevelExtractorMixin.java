package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private ClientLevel level;

    /**
     * Runs our 3-tier O(1) section/cavity + spatial cache + 3D DDA voxel occlusion check BEFORE
     * vanilla's {@code EntityRenderDispatcher.shouldRender} and state extraction.
     *
     * <p>With 10,000 mobs sealed inside a giant cave underneath a superflat world, all 10,000
     * are rejected here in microseconds before any renderer lookup, pose interpolation, or
     * shadow/model extraction occurs.
     */
    @Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
    private void randomfps$cullOccludedEntity(
            Entity entity,
            Frustum frustum,
            double camX,
            double camY,
            double camZ,
            float partialTick,
            long fadeInTimeMillis,
            CallbackInfoReturnable<Boolean> cir
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || entity == null) {
            return;
        }

        // Never cull the camera entity, local player, or any mount/vehicle carrying them
        Entity cameraEntity = this.minecraft.getCameraEntity();
        if (entity == cameraEntity || entity == this.minecraft.player) {
            return;
        }
        if (cameraEntity != null && entity.hasIndirectPassenger(cameraEntity)) {
            return;
        }
        if (this.minecraft.player != null && entity.hasIndirectPassenger(this.minecraft.player)) {
            return;
        }

        // Always keep glowing entities (spectral outline) visible through walls
        if (this.minecraft.shouldEntityAppearGlowing(entity)) {
            return;
        }
        if (!cfg.cullNamedEntities && entity.shouldShowName()) {
            return;
        }

        AABB box = entity.getBoundingBox();
        CullingEngine engine = RandomFpsMod.getEngine();
        if (!engine.isEntityVisible(
                entity.getId(),
                box.minX, box.minY, box.minZ,
                box.maxX, box.maxY, box.maxZ,
                cfg
        )) {
            cir.setReturnValue(false);
        }
    }

    /**
     * Keeps {@link io.github.acertainyoyo.randomfps.occlusion.VoxelOcclusionGrid} synchronized in
     * O(1) the exact instant a block is placed or broken.
     */
    @Inject(
            method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD")
    )
    private void randomfps$onBlockStateChanged(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        boolean oldOpaque = oldState.isSolidRender();
        boolean newOpaque = newState.isSolidRender();
        if (oldOpaque != newOpaque) {
            RandomFpsMod.getEngine().getGrid().updateBlockIfPresent(pos.getX(), pos.getY(), pos.getZ(), newOpaque);
        }
    }

    @Inject(method = "blockChanged", at = @At("HEAD"))
    private void randomfps$onBlockChanged(BlockPos pos, int flags, CallbackInfo ci) {
        if (this.level != null) {
            BlockState state = this.level.getBlockState(pos);
            RandomFpsMod.getEngine().getGrid().updateBlockIfPresent(
                    pos.getX(), pos.getY(), pos.getZ(), state.isSolidRender()
            );
        }
    }
}
