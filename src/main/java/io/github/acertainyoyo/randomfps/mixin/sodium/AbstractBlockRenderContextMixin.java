package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.MeshingThreadContext;
import net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractBlockRenderContext.class, remap = false)
public abstract class AbstractBlockRenderContextMixin {
    @Shadow
    protected BlockAndTintGetter level;

    @Shadow
    protected BlockState state;

    @Shadow
    @Final
    private BlockPos.MutableBlockPos cachedPositionObject;

    @Inject(method = "shouldDrawSide", at = @At("RETURN"), cancellable = true)
    private void randomfps$cullSealedOrHiddenFace(Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            return;
        }

        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled) {
            return;
        }

        // Optional interior leaf-to-leaf face culling in Fancy/Cutout graphics mode
        if (cfg.aggressiveLeafCulling
                && this.state != null
                && this.state.getBlock() instanceof LeavesBlock
                && this.level != null) {
            BlockState neighbor = this.level.getBlockState(this.cachedPositionObject);
            if (neighbor.getBlock() instanceof LeavesBlock) {
                cir.setReturnValue(false);
                return;
            }
        }

        // Skip block faces bordering sealed internal bubbles or currently unreachable cave cavities
        MeshingThreadContext ctx = MeshingThreadContext.get();
        if (ctx.isActive() && ctx.shouldSkipFaceIntoNeighbor(
                this.cachedPositionObject.getX(),
                this.cachedPositionObject.getY(),
                this.cachedPositionObject.getZ()
        )) {
            cir.setReturnValue(false);
        }
    }
}
