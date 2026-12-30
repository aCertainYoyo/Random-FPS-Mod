package io.github.acertainyoyo.randomfps.mixin.mc;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelExtractorMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    /**
     * Runs our 3-tier O(1) section/cavity + spatial cache + 3D DDA voxel occlusion check BEFORE
     * vanilla's {@code EntityRenderDispatcher.shouldRender} and state extraction.
     */
    @Redirect(
            method = "extractVisibleEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"
            )
    )
    private boolean randomfps$cullOccludedEntity(
            EntityRenderDispatcher dispatcher,
            Entity entity,
            Frustum frustum,
            double camX,
            double camY,
            double camZ
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (cfg.enabled && entity != null) {
            Entity cameraEntity = this.minecraft.getCameraEntity();
            boolean protectedEntity = (entity == cameraEntity || entity == this.minecraft.player)
                    || (cameraEntity != null && entity.hasIndirectPassenger(cameraEntity))
                    || (this.minecraft.player != null && entity.hasIndirectPassenger(this.minecraft.player))
                    || this.minecraft.shouldEntityAppearGlowing(entity)
                    || (!cfg.cullNamedEntities && entity.shouldShowName());

            if (!protectedEntity) {
                AABB box = entity.getBoundingBox();
                CullingEngine engine = RandomFpsMod.getEngine();
                if (!engine.isEntityVisible(
                        entity.getId(),
                        box.minX, box.minY, box.minZ,
                        box.maxX, box.maxY, box.maxZ,
                        cfg
                )) {
                    return false;
                }
            }
        }
        return dispatcher.shouldRender(entity, frustum, camX, camY, camZ);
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
    private void randomfps$onBlockChanged(
            BlockGetter level,
            BlockPos pos,
            BlockState oldState,
            BlockState newState,
            int flags,
            CallbackInfo ci
    ) {
        boolean oldOpaque = oldState.isSolidRender();
        boolean newOpaque = newState.isSolidRender();
        if (oldOpaque != newOpaque) {
            RandomFpsMod.getEngine().getGrid().updateBlockIfPresent(pos.getX(), pos.getY(), pos.getZ(), newOpaque);
        }
    }
}
