package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.RenderRegionExt;
import io.github.acertainyoyo.randomfps.access.RenderSectionExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import io.github.acertainyoyo.randomfps.occlusion.SectionFaceBounds;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces Sodium's loose +/-3 block section-wide directional face culling in
 * {@link DefaultChunkRenderer} with exact double-precision camera-plane culling against
 * each section's tight {@link SectionFaceBounds}.
 *
 * <p>Only the 1–4 {@link RenderRegion}s containing or touching the camera invalidate their
 * cached {@link MultiDrawBatch} on block movement; distant regions keep Sodium's batch cache hot.
 */
@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class DefaultChunkRendererMixin {
    @Unique
    private static CameraTransform randomfps$prepareCamera;

    @Unique
    private static RenderRegion randomfps$fillRegion;

    @Unique
    private static CameraTransform randomfps$fillCamera;

    @Inject(method = "prepare", at = @At("HEAD"))
    private void randomfps$onPrepareStart(
            ChunkRenderListIterable renderLists,
            CameraTransform camera,
            boolean useTranslucencySorting,
            CallbackInfo ci
    ) {
        randomfps$prepareCamera = camera;
    }

    @Inject(method = "prepare", at = @At("RETURN"))
    private void randomfps$onPrepareEnd(
            ChunkRenderListIterable renderLists,
            CameraTransform camera,
            boolean useTranslucencySorting,
            CallbackInfo ci
    ) {
        randomfps$prepareCamera = null;
    }

    @Redirect(
            method = "prepare",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getCachedBatch(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;"
            )
    )
    private MultiDrawBatch randomfps$invalidateNearbyRegionBatch(RenderRegion region, TerrainRenderPass pass) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CameraTransform cam = randomfps$prepareCamera;
        if (cam != null && cfg.enabled && cfg.tightFaceCulling && !RandomFpsMod.getEngine().isSpectatorRelaxed()) {
            RenderRegionExt ext = (RenderRegionExt) (Object) region;
            if (ext.randomfps$updateClampedCameraBlock(cam.intX, cam.intY, cam.intZ)) {
                ext.randomfps$clearCachedBatches();
            }
        }
        return region.getCachedBatch(pass);
    }

    @Inject(method = "fillCommandBuffer", at = @At("HEAD"))
    private static void randomfps$onFillStart(
            MultiDrawBatch batch,
            RenderRegion region,
            SectionRenderDataStorage storage,
            ChunkRenderList renderList,
            CameraTransform camera,
            TerrainRenderPass pass,
            boolean useBlockFaceCulling,
            boolean useLocalIndex,
            CallbackInfo ci
    ) {
        randomfps$fillRegion = region;
        randomfps$fillCamera = camera;
    }

    @Inject(method = "fillCommandBuffer", at = @At("RETURN"))
    private static void randomfps$onFillEnd(
            MultiDrawBatch batch,
            RenderRegion region,
            SectionRenderDataStorage storage,
            ChunkRenderList renderList,
            CameraTransform camera,
            TerrainRenderPass pass,
            boolean useBlockFaceCulling,
            boolean useLocalIndex,
            CallbackInfo ci
    ) {
        randomfps$fillRegion = null;
        randomfps$fillCamera = null;
    }

    @Redirect(
            method = "fillCommandBuffer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer;getVisibleFaces(IIIIII)I"
            )
    )
    private static int randomfps$computeTightVisibleFaces(
            int camIntX, int camIntY, int camIntZ,
            int chunkX, int chunkY, int chunkZ
    ) {
        int sodiumMask = DefaultChunkRenderer.getVisibleFaces(camIntX, camIntY, camIntZ, chunkX, chunkY, chunkZ);

        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        CullingEngine engine = RandomFpsMod.getEngine();
        RenderRegion region = randomfps$fillRegion;
        CameraTransform camera = randomfps$fillCamera;

        if (!cfg.enabled || !cfg.tightFaceCulling || engine.isSpectatorRelaxed()
                || region == null || camera == null) {
            return sodiumMask;
        }

        int localX = chunkX - region.getChunkX();
        int localY = chunkY - region.getChunkY();
        int localZ = chunkZ - region.getChunkZ();
        RenderSection section = ((RenderRegionExt) (Object) region)
                .randomfps$getSection(LocalSectionIndex.pack(localX, localY, localZ));

        SectionFaceBounds bounds = section != null
                ? ((RenderSectionExt) (Object) section).randomfps$getFaceBounds()
                : null;
        if (bounds == null) {
            bounds = SectionFaceBounds.FULL_SECTION;
        }

        double localCamX = camera.x - (chunkX << 4);
        double localCamY = camera.y - (chunkY << 4);
        double localCamZ = camera.z - (chunkZ << 4);

        int tightMask = bounds.computeVisibleFaceMask(localCamX, localCamY, localCamZ);
        int finalMask = sodiumMask & tightMask;

        int sodiumBits = Integer.bitCount(sodiumMask);
        int finalBits = Integer.bitCount(finalMask);
        engine.getStats().recordFaceBuckets(sodiumBits, Math.max(0, sodiumBits - finalBits));

        return finalMask;
    }
}
