package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.RenderSectionExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import io.github.acertainyoyo.randomfps.occlusion.SectionOcclusionData;
import io.github.acertainyoyo.randomfps.occlusion.SectionScanner;
import io.github.acertainyoyo.randomfps.occlusion.VisibleSectionTracker;
import io.github.acertainyoyo.randomfps.occlusion.VoxelOcclusionGrid;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.estimation.UploadResourceBudget;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkJobCollector;
import net.caffeinemc.mods.sodium.client.render.chunk.storage.SectionStorage;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class RenderSectionManagerMixin {
    @Shadow
    @Final
    private ClientLevel level;

    @Shadow
    @Final
    private SectionStorage renderSections;

    @Shadow
    public abstract void scheduleRebuild(int x, int y, int z, boolean important);

    @Inject(method = "onSectionAdded", at = @At("TAIL"))
    private void randomfps$onSectionAdded(int x, int y, int z, CallbackInfo ci) {
        randomfps$rescanSection(x, y, z);
    }

    @Inject(method = "scheduleRebuild", at = @At("HEAD"))
    private void randomfps$onScheduleRebuild(int x, int y, int z, boolean important, CallbackInfo ci) {
        randomfps$rescanSection(x, y, z);
    }

    @org.spongepowered.asm.mixin.Unique
    private void randomfps$rescanSection(int x, int y, int z) {
        if (this.level == null) {
            return;
        }
        int sectionIdx = this.level.getSectionIndexFromSectionY(y);
        LevelChunk chunk = this.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        if (chunk == null) {
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        if (sectionIdx < 0 || sectionIdx >= sections.length) {
            return;
        }
        SectionOcclusionData data = SectionScanner.scan(sections[sectionIdx]);
        RandomFpsMod.getEngine().getGrid().putSection(x, y, z, data);
    }

    @Inject(method = "onSectionRemoved", at = @At("HEAD"))
    private void randomfps$onSectionRemoved(int x, int y, int z, CallbackInfo ci) {
        CullingEngine engine = RandomFpsMod.getEngine();
        engine.getGrid().removeSection(x, y, z);
        engine.removePartialCavitySection(VoxelOcclusionGrid.packSectionKey(x, y, z));
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void randomfps$onDestroy(CallbackInfo ci) {
        RandomFpsMod.getEngine().resetWorld();
    }

    /**
     * Fixes Sodium's empty-section entity visibility leak:
     * Sodium's {@code SectionTree.isBoxVisible} calls {@code isSectionEmpty} when a section is not
     * in the render tree, assuming empty sections are always visible. That causes every mob inside
     * a large hollow underground cave (whose middle sections contain only air) to pass visibility!
     *
     * <p>By consulting {@link VisibleSectionTracker}, empty sections in the open sky stay visible,
     * while empty sections sealed inside underground caves return {@code false} in O(1).
     */
    @Inject(method = "isSectionEmpty", at = @At("HEAD"), cancellable = true)
    private void randomfps$fixEmptySectionEntityLeak(int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();
        if (!cfg.enabled || !cfg.strictEmptySectionEntityCulling || engine.isSpectatorRelaxed()) {
            return;
        }
        VisibleSectionTracker.Snapshot snap = engine.getVisibleSections().getSnapshot();
        if (snap.isValid() && !snap.isSectionReachable(x, y, z)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * Defers meshing/uploading completely unreachable underground chunk sections so sealed caves
     * don't burn CPU meshing time or VRAM until they actually become visible.
     */
    @Inject(
            method = "submitSectionTask(Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/executor/ChunkJobCollector;Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/estimation/UploadResourceBudget;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void randomfps$deferOccludedSectionBuild(
            ChunkJobCollector collector,
            RenderSection section,
            UploadResourceBudget budget,
            CallbackInfo ci
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();
        if (!cfg.enabled || !cfg.deferOccludedChunkBuilds || engine.isSpectatorRelaxed()) {
            return;
        }
        VisibleSectionTracker.Snapshot snap = engine.getVisibleSections().getSnapshot();
        if (!snap.isValid()) {
            return;
        }
        int sx = section.getChunkX();
        int sy = section.getChunkY();
        int sz = section.getChunkZ();

        // Always allow sections within Chebyshev distance 1 of camera section for instant responsiveness
        if (Math.abs(sx - snap.getOriginX()) <= 1
                && Math.abs(sy - snap.getOriginY()) <= 1
                && Math.abs(sz - snap.getOriginZ()) <= 1) {
            return;
        }

        if (!snap.isSectionReachable(sx, sy, sz)) {
            engine.getStats().recordDeferredBuild();
            ci.cancel();
        }
    }

    /**
     * Checks sections whose sealed underground cavities were skipped during meshing.
     * The instant any previously skipped cavity becomes reachable (e.g., player digs through
     * the surface or discovers a cave mouth), schedules an urgent rebuild.
     */
    @Inject(method = "finalizeRenderLists", at = @At("TAIL"))
    private void randomfps$checkNewlyExposedCavities(
            Camera camera,
            Viewport viewport,
            FogParameters fogParameters,
            boolean forceSync,
            CallbackInfo ci
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();
        if (!cfg.enabled || !cfg.sealedCavityMeshCulling || !engine.hasPartialCavitySections()) {
            return;
        }

        VisibleSectionTracker.Snapshot snap = engine.getVisibleSections().getSnapshot();
        if (!snap.isValid()) {
            return;
        }

        LongArrayList keys = engine.snapshotPartialCavitySections();
        if (keys == null) {
            return;
        }

        VoxelOcclusionGrid grid = engine.getGrid();
        boolean spectator = engine.isSpectatorRelaxed();

        for (int i = 0, n = keys.size(); i < n; i++) {
            long key = keys.getLong(i);
            int sx = VoxelOcclusionGrid.unpackSectionX(key);
            int sy = VoxelOcclusionGrid.unpackSectionY(key);
            int sz = VoxelOcclusionGrid.unpackSectionZ(key);

            RenderSection section = this.renderSections.getCurrent(sx, sy, sz);
            if (section == null || section.isDisposed()) {
                engine.removePartialCavitySection(key);
                continue;
            }

            RenderSectionExt ext = (RenderSectionExt) (Object) section;
            long builtMask = ext.randomfps$getBuiltCavityMask();
            if (builtMask == ~0L) {
                engine.removePartialCavitySection(key);
                continue;
            }

            long reachableNow = spectator ? ~0L : snap.getReachableCavityMask(grid, sx, sy, sz);
            if ((reachableNow & ~builtMask) != 0L) {
                ext.randomfps$setBuiltCavityMask(~0L);
                engine.removePartialCavitySection(key);
                this.scheduleRebuild(sx, sy, sz, true);
            }
        }
    }
}
