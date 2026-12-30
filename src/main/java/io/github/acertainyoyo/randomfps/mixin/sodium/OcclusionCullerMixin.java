package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import io.github.acertainyoyo.randomfps.occlusion.SectionOcclusionData;
import io.github.acertainyoyo.randomfps.occlusion.VisibleSectionTracker;
import io.github.acertainyoyo.randomfps.occlusion.VoxelOcclusionGrid;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.RenderSectionVisitor;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.util.collections.WriteQueue;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Deep integration into Sodium 0.8.x's {@link OcclusionCuller}:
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
    private static void visitNeighbors(
            WriteQueue<RenderSection> queue,
            RenderSection section,
            int outgoing,
            int frame
    ) {
        throw new AssertionError();
    }

    @Unique
    private Viewport randomfps$viewport;

    @Unique
    private SectionPos randomfps$origin;

    @Unique
    private VisibleSectionTracker.Builder randomfps$trackerBuilder;

    @Unique
    private int randomfps$nearbyReachabilityMask = VoxelOcclusionGrid.ALL_NEARBY_27;

    @Unique
    private boolean randomfps$strictActive;

    @Unique
    private boolean randomfps$inNearbyPass;

    @Unique
    private int randomfps$nearbyCulledCount;

    @ModifyVariable(method = "findVisible", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private RenderSectionVisitor randomfps$wrapVisitorAndBegin(
            RenderSectionVisitor originalVisitor,
            RenderSectionVisitor visitorArg,
            Viewport viewport,
            float searchDistance,
            boolean useOcclusionCulling,
            int frame
    ) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();

        this.randomfps$viewport = viewport;
        this.randomfps$origin = viewport.getChunkCoord();
        this.randomfps$nearbyCulledCount = 0;
        this.randomfps$inNearbyPass = false;
        this.randomfps$strictActive = cfg.enabled
                && cfg.strictCaveCulling
                && !engine.isSpectatorRelaxed()
                && useOcclusionCulling;

        CameraTransform transform = viewport.getTransform();
        long camCavityMask = engine.getGrid().computeCameraOriginCavityMask(
                transform.x, transform.y, transform.z, CullingEngine.CAMERA_PROBE_MARGIN
        );

        this.randomfps$trackerBuilder = new VisibleSectionTracker.Builder(
                1024,
                this.randomfps$origin.getX(),
                this.randomfps$origin.getY(),
                this.randomfps$origin.getZ(),
                camCavityMask
        );

        if (this.randomfps$strictActive) {
            this.randomfps$nearbyReachabilityMask = engine.getGrid().computeNearbyReachabilityMask(
                    transform.x, transform.y, transform.z, CullingEngine.CAMERA_PROBE_MARGIN
            );
        } else {
            this.randomfps$nearbyReachabilityMask = VoxelOcclusionGrid.ALL_NEARBY_27;
        }

        return section -> {
            VisibleSectionTracker.Builder builder = this.randomfps$trackerBuilder;
            SectionPos origin = this.randomfps$origin;
            if (builder != null && origin != null) {
                int sx = section.getChunkX();
                int sy = section.getChunkY();
                int sz = section.getChunkZ();
                int dx = sx - origin.getX();
                int dy = sy - origin.getY();
                int dz = sz - origin.getZ();

                if (dx == 0 && dy == 0 && dz == 0) {
                    builder.markOrigin(sx, sy, sz);
                } else {
                    int incoming = this.randomfps$inNearbyPass ? 0 : section.getIncomingDirections();
                    if (incoming == 0) {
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
                    } else {
                        builder.markVisible(sx, sy, sz, incoming);
                    }
                }
            }
            originalVisitor.visit(section);
        };
    }

    @Inject(method = "findVisible", at = @At("RETURN"))
    private void randomfps$onFindVisibleEnd(
            RenderSectionVisitor visitor,
            Viewport viewport,
            float searchDistance,
            boolean useOcclusionCulling,
            int frame,
            CallbackInfo ci
    ) {
        VisibleSectionTracker.Builder builder = this.randomfps$trackerBuilder;
        this.randomfps$trackerBuilder = null;
        this.randomfps$viewport = null;
        this.randomfps$origin = null;
        this.randomfps$inNearbyPass = false;

        CullingEngine engine = RandomFpsMod.getEngine();
        if (builder != null) {
            engine.getVisibleSections().publish(builder.build());
            engine.getStats().setNearbySectionsCulled(this.randomfps$nearbyCulledCount);
        }
    }

    @Redirect(
            method = "initWithinWorld",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller;visitNeighbors(Lnet/caffeinemc/mods/sodium/client/util/collections/WriteQueue;Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;II)V"
            )
    )
    private void randomfps$restrictOriginOutgoingDirections(
            WriteQueue<RenderSection> queue,
            RenderSection originSection,
            int outgoing,
            int frame
    ) {
        if (this.randomfps$strictActive && this.randomfps$viewport != null) {
            CameraTransform t = this.randomfps$viewport.getTransform();
            int camOutgoing = RandomFpsMod.getEngine().getGrid().computeCameraOriginOutgoingMask(
                    t.x, t.y, t.z, CullingEngine.CAMERA_PROBE_MARGIN
            );
            outgoing &= camOutgoing;
        }
        visitNeighbors(queue, originSection, outgoing, frame);
    }

    @Inject(method = "addNearbySections", at = @At("HEAD"))
    private void randomfps$onNearbyStart(
            RenderSectionVisitor visitor,
            Viewport viewport,
            int frame,
            CallbackInfo ci
    ) {
        this.randomfps$inNearbyPass = true;
    }

    @Inject(method = "addNearbySections", at = @At("RETURN"))
    private void randomfps$onNearbyEnd(
            RenderSectionVisitor visitor,
            Viewport viewport,
            int frame,
            CallbackInfo ci
    ) {
        this.randomfps$inNearbyPass = false;
    }

    @Redirect(
            method = "addNearbySections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/OcclusionCuller;isWithinNearbySectionFrustum(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSection;)Z"
            )
    )
    private boolean randomfps$filterNearbySection(Viewport viewport, RenderSection section) {
        if (this.randomfps$strictActive && this.randomfps$origin != null) {
            int dx = section.getChunkX() - this.randomfps$origin.getX();
            int dy = section.getChunkY() - this.randomfps$origin.getY();
            int dz = section.getChunkZ() - this.randomfps$origin.getZ();
            if (Math.abs(dx) <= 1 && Math.abs(dy) <= 1 && Math.abs(dz) <= 1) {
                int bit = 1 << VoxelOcclusionGrid.nearbyBitIndex(dx, dy, dz);
                if ((this.randomfps$nearbyReachabilityMask & bit) == 0) {
                    this.randomfps$nearbyCulledCount++;
                    return false;
                }
            }
        }
        return OcclusionCuller.isWithinNearbySectionFrustum(viewport, section);
    }
}
