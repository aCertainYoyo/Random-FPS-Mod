package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.RenderSectionExt;
import io.github.acertainyoyo.randomfps.access.RenderSectionManagerExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.ChunkDistancePolicy;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import io.github.acertainyoyo.randomfps.occlusion.SectionOcclusionData;
import io.github.acertainyoyo.randomfps.occlusion.SectionScanner;
import io.github.acertainyoyo.randomfps.occlusion.VisibleSectionTracker;
import io.github.acertainyoyo.randomfps.occlusion.VoxelOcclusionGrid;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.caffeinemc.mods.sodium.client.gpu.arena.staging.StagingBuffer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.storage.SectionStorage;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class RenderSectionManagerMixin implements RenderSectionManagerExt {
    @Shadow
    @Final
    private ClientLevel level;

    @Shadow
    @Final
    private SectionStorage renderSections;

    @Shadow
    private Vector3dc cameraPosition;

    @Shadow
    public abstract void scheduleRebuild(int x, int y, int z, boolean important);

    /**
     * Zero-stutter section registration:
     * Runs ONLY the ~30ns palette check ({@code ALL_AIR} / {@code ALL_SOLID}) on the main thread.
     * Mixed sections are only scanned on the main thread if they are inside the camera's immediate
     * 3x3x3 neighborhood (&lt;=27 sections); all other mixed sections are populated FOR FREE on
     * Sodium's parallel {@code ChunkBuilder} worker threads!
     */
    @Inject(method = "onSectionAdded", at = @At("TAIL"))
    private void randomfps$onSectionAdded(int x, int y, int z, CallbackInfo ci) {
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

        LevelChunkSection chunkSection = sections[sectionIdx];
        SectionOcclusionData fast = SectionScanner.scanPaletteFastOnly(chunkSection);
        CullingEngine engine = RandomFpsMod.getEngine();
        if (fast != null) {
            engine.getGrid().putSection(x, y, z, fast);
            return;
        }

        // Mixed section: only scan synchronously if right around the camera (<= 27 sections).
        // Everything else is filled in parallel by ChunkBuilderMeshingTaskMixin!
        if (Math.abs(x - engine.getCamSectionX()) <= 1
                && Math.abs(y - engine.getCamSectionY()) <= 1
                && Math.abs(z - engine.getCamSectionZ()) <= 1) {
            engine.getGrid().putSection(x, y, z, SectionScanner.scan(chunkSection));
        }
    }

    @Override
    public void randomfps$ensureCameraNeighborhoodScanned(int camSX, int camSY, int camSZ) {
        if (this.level == null) {
            return;
        }
        VoxelOcclusionGrid grid = RandomFpsMod.getEngine().getGrid();
        int minSY = this.level.getMinSectionY();
        int maxSY = this.level.getMaxSectionY();

        for (int dx = -1; dx <= 1; dx++) {
            int sx = camSX + dx;
            for (int dz = -1; dz <= 1; dz++) {
                int sz = camSZ + dz;
                LevelChunk chunk = null;
                for (int dy = -1; dy <= 1; dy++) {
                    int sy = camSY + dy;
                    if (sy < minSY || sy > maxSY) {
                        continue;
                    }
                    if (grid.getSection(sx, sy, sz) != null) {
                        continue;
                    }
                    if (chunk == null) {
                        chunk = this.level.getChunkSource().getChunk(sx, sz, ChunkStatus.FULL, false);
                        if (chunk == null) {
                            break;
                        }
                    }
                    int sectionIdx = this.level.getSectionIndexFromSectionY(sy);
                    LevelChunkSection[] sections = chunk.getSections();
                    if (sectionIdx >= 0 && sectionIdx < sections.length) {
                        grid.putSection(sx, sy, sz, SectionScanner.scan(sections[sectionIdx]));
                    }
                }
            }
        }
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
     * Empty sky sections visited by {@code OcclusionCuller} remain visible, while empty sections
     * inside sealed hollow underground caves return {@code false} in O(1).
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
     * Allows newly compiled sections anywhere within render distance (not just within 64 blocks)
     * to patch straight into Sodium's active {@code SectionTree} on the exact frame they finish
     * meshing. {@code SectionTree.patchMarkPresent} only patches sections already reachable in the
     * occlusion tree, so occluded caves remain strictly culled.
     */
    @Inject(method = "isSectionImmediatePresentationCandidate", at = @At("HEAD"), cancellable = true)
    private void randomfps$enableFullDistanceImmediatePresentation(
            Viewport viewport,
            RenderSection section,
            CallbackInfoReturnable<Boolean> cir
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (cfg.enabled && cfg.fastChunkLoading && cfg.instantChunkLoading && this.cameraPosition != null) {
            cir.setReturnValue(true);
        }
    }

    /**
     * Boosts Sodium's per-frame upload duration budget so newly compiled chunks submit and upload
     * without artificial frame-budget stalls.
     */
    @Redirect(
            method = "updateChunks",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/lang/Math;max(JJ)J"
            )
    )
    private long randomfps$boostUploadDurationBudget(long frameFractionBudget, long minBudgetNanos) {
        long base = Math.max(frameFractionBudget, minBudgetNanos);
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled) {
            return base;
        }
        return ChunkDistancePolicy.computeUploadDurationBudgetNanos(
                base, cfg.fastChunkLoading, cfg.instantChunkLoading, cfg.chunkLoadSpeedBoost
        );
    }

    /**
     * Expands Sodium's per-frame upload size limit in {@code updateChunks} when Instant Chunk
     * Loading is active so large terrain bursts are not artificially cut off mid-load.
     * {@code MappedStagingBuffer.enqueueCopy} safely falls back to direct GPU writes if needed.
     */
    @Redirect(
            method = "updateChunks",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/gpu/arena/staging/StagingBuffer;getUploadSizeLimit(J)J"
            )
    )
    private long randomfps$boostUploadSizeLimit(StagingBuffer stagingBuffer, long avgFrameDuration) {
        long base = stagingBuffer.getUploadSizeLimit(avgFrameDuration);
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.enabled) {
            return base;
        }
        return ChunkDistancePolicy.computeUploadSizeBudgetBytes(
                base, cfg.fastChunkLoading, cfg.instantChunkLoading
        );
    }

    /**
     * Checks sections whose floor-sealed underground cavities were skipped during meshing.
     * Schedules a non-blocking async rebuild if a skipped cavity ever becomes reachable.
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
                // Async non-blocking rebuild — never stalls the main render thread!
                this.scheduleRebuild(sx, sy, sz, false);
            }
        }
    }
}
