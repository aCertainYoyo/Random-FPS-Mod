package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import io.github.acertainyoyo.randomfps.occlusion.SectionOcclusionData;
import io.github.acertainyoyo.randomfps.occlusion.VisibleSectionTracker;
import io.github.acertainyoyo.randomfps.occlusion.VoxelOcclusionGrid;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.collections.WriteQueue;
import net.caffeinemc.mods.sodium.client.util.task.CancellationToken;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Deep integration into Sodium's {@link OcclusionCuller}:
 * <ol>
 *   <li>Masks the origin section's outgoing directions in {@code initWithinWorld} to ONLY the
 *       boundary faces actually reachable from the camera's exact air cavity — preventing Sodium
 *       from leaking through a solid floor into underground caves.</li>
 *   <li>Filters {@code addNearbySections} through exact 3x3x3 camera-cavity reachability —
 *       preventing Sodium from unconditionally adding all 9 cave sections below a solid floor.</li>
 *   <li>Tracks every reachable section (including empty air sections!) plus its incoming face
 *       mask in {@link VisibleSectionTracker} so hollow underground caves and sealed cavities
 *       never leak entities, block entities, or particles.</li>
 * </ol>
 */
@Mixin(value = OcclusionCuller.class, remap = false)
public abstract class OcclusionCullerMixin {
    @Shadow
    private Viewport viewport;

    @Shadow
    private SectionPos origin;

    @Shadow
    protected abstract void visitNeighbors(
            WriteQueue<RenderSection> queue,
            RenderSection section,
            int outgoingWide,
            int outgoingRegular,
            int outgoingLocal,
            SectionPos inBoundsOrigin
    );

    @Shadow
    protected abstract void visitAll(RenderSection section);

    @Unique
    private VisibleSectionTracker.Builder randomfps$trackerBuilder;

    @Unique
    private int randomfps$nearbyReachabilityMask = VoxelOcclusionGrid.ALL_NEARBY_27;

    @Unique
    private boolean randomfps$strictActive;

    @Unique
    private int randomfps$nearbyCulledCount;

    @Inject(method = "findVisible", at = @At("HEAD"))
    private void randomfps$onFindVisibleStart(
            OcclusionCuller.GraphOcclusionVisitor visitorWide,
            OcclusionCuller.GraphOcclusionVisitor visitorRegular,
            OcclusionCuller.VisibilityTestingVisitor visitorLocal,
            Viewport viewport,
            float searchDistanceRegular,
            float searchDistanceLocal,
            boolean useOcclusionCulling,
            CancellationToken cancellationToken,
            CallbackInfo ci
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();

        this.randomfps$nearbyCulledCount = 0;
        this.randomfps$strictActive = cfg.enabled
                && cfg.strictCaveCulling
                && !engine.isSpectatorRelaxed()
                && useOcclusionCulling;

        CameraTransform transform = viewport.getTransform();
        SectionPos originPos = viewport.getChunkCoord();

        long camCavityMask = engine.getGrid().computeCameraOriginCavityMask(
                transform.x, transform.y, transform.z, CullingEngine.CAMERA_PROBE_MARGIN
        );

        this.randomfps$trackerBuilder = new VisibleSectionTracker.Builder(
                1024, originPos.getX(), originPos.getY(), originPos.getZ(), camCavityMask
        );

        if (this.randomfps$strictActive) {
            this.randomfps$nearbyReachabilityMask = engine.getGrid().computeNearbyReachabilityMask(
                    transform.x, transform.y, transform.z, CullingEngine.CAMERA_PROBE_MARGIN
            );
        } else {
            this.randomfps$nearbyReachabilityMask = VoxelOcclusionGrid.ALL_NEARBY_27;
        }
    }

    @Inject(method = "findVisible", at = @At("RETURN"))
    private void randomfps$onFindVisibleEnd(
            OcclusionCuller.GraphOcclusionVisitor visitorWide,
            OcclusionCuller.GraphOcclusionVisitor visitorRegular,
            OcclusionCuller.VisibilityTestingVisitor visitorLocal,
            Viewport viewport,
            float searchDistanceRegular,
            float searchDistanceLocal,
            boolean useOcclusionCulling,
            CancellationToken cancellationToken,
            CallbackInfo ci
    ) {
        VisibleSectionTracker.Builder builder = this.randomfps$trackerBuilder;
        this.randomfps$trackerBuilder = null;

        CullingEngine engine = RandomFpsMod.getEngine();
        if (builder != null && (cancellationToken == null || !cancellationToken.isCancelled())) {
            engine.getVisibleSections().publish(builder.build());
            engine.getStats().setNearbySectionsCulled(this.randomfps$nearbyCulledCount);
        }
    }

    @Redirect(
            method = "initWithinWorld",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller;visitNeighbors(Lnet/caffeinemc/mods/sodium/client/util/collections/WriteQueue;Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;IIILnet/minecraft/core/SectionPos;)V"
            )
    )
    private void randomfps$restrictOriginOutgoingDirections(
            OcclusionCuller instance,
            WriteQueue<RenderSection> queue,
            RenderSection originSection,
            int outgoingWide,
            int outgoingRegular,
            int outgoingLocal,
            SectionPos inBoundsOrigin
    ) {
        if (this.randomfps$strictActive && this.viewport != null) {
            CameraTransform t = this.viewport.getTransform();
            int camOutgoing = RandomFpsMod.getEngine().getGrid().computeCameraOriginOutgoingMask(
                    t.x, t.y, t.z, CullingEngine.CAMERA_PROBE_MARGIN
            );
            outgoingLocal &= camOutgoing;
            outgoingRegular &= camOutgoing;
            outgoingWide &= camOutgoing;
        }
        this.visitNeighbors(queue, originSection, outgoingWide, outgoingRegular, outgoingLocal, inBoundsOrigin);
    }

    @Redirect(
            method = "processQueue",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller$GraphOcclusionVisitor;visit(Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;Z)V",
                    ordinal = 0
            )
    )
    private void randomfps$recordRegularVisibleSection(
            OcclusionCuller.GraphOcclusionVisitor visitor,
            RenderSection section,
            boolean visible
    ) {
        // Recording REGULAR (360-degree camera-cavity occlusion-reachable sections) guarantees
        // zero flicker during rapid 180-degree camera turns while still excluding 100% of sealed
        // underground caves (since initWithinWorld & addNearbySections mask REGULAR too).
        if (this.randomfps$trackerBuilder != null) {
            this.randomfps$trackerBuilder.markVisible(
                    section.getChunkX(),
                    section.getChunkY(),
                    section.getChunkZ(),
                    section.getIncomingDirectionsRegular()
            );
        }
        visitor.visit(section, visible);
    }

    @Inject(method = "visitAll", at = @At("HEAD"))
    private void randomfps$recordVisitAllSection(RenderSection section, CallbackInfo ci) {
        VisibleSectionTracker.Builder builder = this.randomfps$trackerBuilder;
        if (builder == null || this.origin == null) {
            return;
        }
        int sx = section.getChunkX();
        int sy = section.getChunkY();
        int sz = section.getChunkZ();

        int dx = sx - this.origin.getX();
        int dy = sy - this.origin.getY();
        int dz = sz - this.origin.getZ();

        if (dx == 0 && dy == 0 && dz == 0) {
            builder.markOrigin(sx, sy, sz);
        } else {
            // Compute exact face entry mask if face-adjacent to origin, else conservative all-faces
            int entryMask = SectionOcclusionData.MASK_ALL;
            if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1) {
                if (dy == -1) entryMask = SectionOcclusionData.MASK_UP;
                else if (dy == 1) entryMask = SectionOcclusionData.MASK_DOWN;
                else if (dz == -1) entryMask = SectionOcclusionData.MASK_SOUTH;
                else if (dz == 1) entryMask = SectionOcclusionData.MASK_NORTH;
                else if (dx == -1) entryMask = SectionOcclusionData.MASK_EAST;
                else if (dx == 1) entryMask = SectionOcclusionData.MASK_WEST;
            }
            builder.markVisible(sx, sy, sz, entryMask);
        }
    }

    @Redirect(
            method = "addNearbySections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller;visitAll(Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;)V"
            )
    )
    private void randomfps$filterNearbySection(OcclusionCuller instance, RenderSection section) {
        if (this.randomfps$strictActive && this.origin != null) {
            int dx = section.getChunkX() - this.origin.getX();
            int dy = section.getChunkY() - this.origin.getY();
            int dz = section.getChunkZ() - this.origin.getZ();
            if (Math.abs(dx) <= 1 && Math.abs(dy) <= 1 && Math.abs(dz) <= 1) {
                int bit = 1 << VoxelOcclusionGrid.nearbyBitIndex(dx, dy, dz);
                if ((this.randomfps$nearbyReachabilityMask & bit) == 0) {
                    this.randomfps$nearbyCulledCount++;
                    return;
                }
            }
        }
        this.visitAll(section);
    }
}
