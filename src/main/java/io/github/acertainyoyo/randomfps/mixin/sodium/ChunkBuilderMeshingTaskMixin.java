package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.RenderSectionExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import io.github.acertainyoyo.randomfps.occlusion.MeshingThreadContext;
import io.github.acertainyoyo.randomfps.occlusion.SectionFaceBounds;
import io.github.acertainyoyo.randomfps.occlusion.SectionOcclusionData;
import io.github.acertainyoyo.randomfps.occlusion.VisibleSectionTracker;
import io.github.acertainyoyo.randomfps.occlusion.VoxelOcclusionGrid;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildContext;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.FluidRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderTask;
import net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.TranslucentGeometryCollector;
import net.caffeinemc.mods.sodium.client.util.task.CancellationToken;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.caffeinemc.mods.sodium.client.world.cloned.ChunkRenderContext;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ChunkBuilderMeshingTask.class, remap = false)
public abstract class ChunkBuilderMeshingTaskMixin extends ChunkBuilderTask<ChunkBuildOutput> {
    @Shadow
    @Final
    private ChunkRenderContext renderContext;

    protected ChunkBuilderMeshingTaskMixin(RenderSection section, int time, Vector3dc absoluteCameraPos) {
        super(section, time, absoluteCameraPos);
    }

    @Inject(
            method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
            at = @At("HEAD")
    )
    private void randomfps$beginMeshing(
            ChunkBuildContext buildContext,
            CancellationToken cancellationToken,
            CallbackInfoReturnable<ChunkBuildOutput> cir
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();

        int sx = this.render.getChunkX();
        int sy = this.render.getChunkY();
        int sz = this.render.getChunkZ();

        VoxelOcclusionGrid grid = engine.getGrid();
        SectionOcclusionData sectionData = grid.getSection(sx, sy, sz);

        boolean filterCavities = cfg.enabled
                && cfg.sealedCavityMeshCulling
                && !engine.isSpectatorRelaxed()
                && sectionData != null
                && sectionData.getOpaqueCount() >= 6
                && !sectionData.isAllSolid();

        long reachableCavityMask = ~0L;
        if (filterCavities && sectionData.hasSolidHorizontalLayer()) {
            VisibleSectionTracker.Snapshot snap = engine.getVisibleSections().getSnapshot();
            if (snap.isValid() && snap.isSectionReachable(sx, sy, sz)) {
                reachableCavityMask = snap.getReachableCavityMask(grid, sx, sy, sz);
            }
        }

        MeshingThreadContext ctx = MeshingThreadContext.get();
        ctx.begin(
                this.render.getOriginX(),
                this.render.getOriginY(),
                this.render.getOriginZ(),
                sectionData,
                reachableCavityMask,
                filterCavities
        );

        if (this.renderContext != null && !this.renderContext.getRenderers().isEmpty()) {
            ctx.getFaceBoundsBuilder().markFullSection();
        }
    }

    /**
     * Captures solid opaque voxels FOR FREE on Sodium's multi-threaded chunk builder workers
     * instead of scanning 4,096 blocks synchronously on the main render thread!
     */
    @Redirect(
            method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/VisGraph;setOpaque(Lnet/minecraft/core/BlockPos;)V",
                    remap = true
            )
    )
    private void randomfps$captureOpaqueVoxelOnWorker(VisGraph visGraph, BlockPos pos) {
        MeshingThreadContext ctx = MeshingThreadContext.get();
        if (ctx.isActive()) {
            ctx.recordOpaqueVoxel(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        }
        visGraph.setOpaque(pos);
    }

    @Redirect(
            method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/FluidRenderer;render(Lnet/caffeinemc/mods/sodium/client/world/LevelSlice;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/caffeinemc/mods/sodium/client/render/chunk/translucent_sorting/TranslucentGeometryCollector;Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildBuffers;)V",
                    remap = true
            )
    )
    private void randomfps$recordFluidBounds(
            FluidRenderer fluidRenderer,
            LevelSlice level,
            BlockState blockState,
            FluidState fluidState,
            BlockPos blockPos,
            BlockPos modelOffset,
            TranslucentGeometryCollector collector,
            ChunkBuildBuffers buffers
    ) {
        MeshingThreadContext ctx = MeshingThreadContext.get();
        if (ctx.isActive()) {
            ctx.getFaceBoundsBuilder().recordBlockVolume(
                    modelOffset.getX(), modelOffset.getY(), modelOffset.getZ()
            );
        }
        fluidRenderer.render(level, blockState, fluidState, blockPos, modelOffset, collector, buffers);
    }

    @Inject(
            method = "execute(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildContext;Lnet/caffeinemc/mods/sodium/client/util/task/CancellationToken;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildOutput;",
            at = @At("RETURN")
    )
    private void randomfps$finishMeshing(
            ChunkBuildContext buildContext,
            CancellationToken cancellationToken,
            CallbackInfoReturnable<ChunkBuildOutput> cir
    ) {
        MeshingThreadContext ctx = MeshingThreadContext.get();
        if (!ctx.isActive()) {
            return;
        }
        SectionFaceBounds bounds = ctx.finishFaceBounds();
        long builtCavityMask = ctx.getBuiltCavityMask();
        boolean completed = cir.getReturnValue() != null;
        SectionOcclusionData builtOpaqueData = completed ? ctx.finishOpaqueData() : null;
        ctx.end();

        if (completed) {
            int sx = this.render.getChunkX();
            int sy = this.render.getChunkY();
            int sz = this.render.getChunkZ();

            CullingEngine engine = RandomFpsMod.getEngine();
            // Publish compact lazy opaque bitset into 64-shard grid (~50 ns, zero BFS!)
            engine.getGrid().putSection(sx, sy, sz, builtOpaqueData);

            RenderSectionExt ext = (RenderSectionExt) (Object) this.render;
            ext.randomfps$setFaceBounds(bounds);
            ext.randomfps$setBuiltCavityMask(builtCavityMask);

            long key = VoxelOcclusionGrid.packSectionKey(sx, sy, sz);
            engine.recordPartialCavitySection(key, builtCavityMask);
        }
    }
}
