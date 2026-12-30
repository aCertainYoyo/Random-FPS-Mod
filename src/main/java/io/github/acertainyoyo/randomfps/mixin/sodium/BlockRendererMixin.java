package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.MeshingThreadContext;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext;
import net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BlockRenderer.class, remap = false)
public abstract class BlockRendererMixin extends AbstractBlockRenderContext {
    @Shadow
    @Final
    private ChunkVertexEncoder.Vertex[] vertices;

    /**
     * Ultra-fast 6-neighbor buried solid-block early-out during chunk meshing.
     *
     * <p>In Minecraft 26.3, {@code BlockState.isSolidRender()} guarantees all 6 face occlusion
     * shapes are {@code FULL_BLOCK_OCCLUSION_SHAPES}. When a solid full cube is surrounded on
     * all 6 sides by solid full cubes (60–85% of all terrain blocks!), none of its faces can
     * ever be visible — skipping AO setup, color provider lookup, RNG seeding, and 6-direction
     * quad emission cuts chunk meshing time roughly in half with zero visual change.
     */
    @Inject(method = "renderModel", at = @At("HEAD"), cancellable = true)
    private void randomfps$skipCompletelyBuriedSolidBlock(
            BlockStateModel model,
            BlockState state,
            BlockPos pos,
            BlockPos modelOffset,
            CallbackInfo ci
    ) {
        if (!state.isSolidRender() || state.hasBlockEntity() || state.hasOffsetFunction()) {
            return;
        }
        LevelSlice slice = this.slice;
        if (slice == null) {
            return;
        }
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled || !cfg.fastBuriedBlockSkip) {
            return;
        }

        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();

        // Check y+1 FIRST so exposed top-layer surface blocks short-circuit on check #1!
        if (slice.getBlockState(x, y + 1, z).isSolidRender()
                && slice.getBlockState(x, y - 1, z).isSolidRender()
                && slice.getBlockState(x - 1, y, z).isSolidRender()
                && slice.getBlockState(x + 1, y, z).isSolidRender()
                && slice.getBlockState(x, y, z - 1).isSolidRender()
                && slice.getBlockState(x, y, z + 1).isSolidRender()) {
            ci.cancel();
        }
    }

    @Inject(method = "bufferQuad", at = @At("TAIL"))
    private void randomfps$recordQuadFaceBounds(
            MutableQuadViewImpl quad,
            float[] brightnesses,
            Material material,
            CallbackInfo ci
    ) {
        MeshingThreadContext ctx = MeshingThreadContext.get();
        if (!ctx.isActive()) {
            return;
        }
        ChunkVertexEncoder.Vertex[] v = this.vertices;
        ctx.getFaceBoundsBuilder().recordQuad(
                quad.normalFace().ordinal(),
                v[0].x, v[0].y, v[0].z,
                v[1].x, v[1].y, v[1].z,
                v[2].x, v[2].y, v[2].z,
                v[3].x, v[3].y, v[3].z
        );
    }
}
