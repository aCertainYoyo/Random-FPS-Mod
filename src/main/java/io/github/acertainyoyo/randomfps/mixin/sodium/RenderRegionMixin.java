package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.access.RenderRegionExt;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = RenderRegion.class, remap = false)
public abstract class RenderRegionMixin implements RenderRegionExt {
    @Shadow
    @Final
    private RenderSection[] sections;

    @Shadow
    public abstract int getOriginX();

    @Shadow
    public abstract int getOriginY();

    @Shadow
    public abstract int getOriginZ();

    @Shadow
    protected abstract void clearAllCachedBatches();

    @Unique
    private int randomfps$lastClampedCamX = Integer.MIN_VALUE;

    @Unique
    private int randomfps$lastClampedCamY = Integer.MIN_VALUE;

    @Unique
    private int randomfps$lastClampedCamZ = Integer.MIN_VALUE;

    @Override
    public RenderSection randomfps$getSection(int localIndex) {
        if (localIndex < 0 || localIndex >= this.sections.length) {
            return null;
        }
        return this.sections[localIndex];
    }

    @Override
    public boolean randomfps$updateClampedCameraBlock(int camBlockX, int camBlockY, int camBlockZ) {
        int minX = getOriginX() - 1;
        int maxX = getOriginX() + (RenderRegion.REGION_WIDTH << 4) + 1;
        int minY = getOriginY() - 1;
        int maxY = getOriginY() + (RenderRegion.REGION_HEIGHT << 4) + 1;
        int minZ = getOriginZ() - 1;
        int maxZ = getOriginZ() + (RenderRegion.REGION_LENGTH << 4) + 1;

        int cx = Math.clamp(camBlockX, minX, maxX);
        int cy = Math.clamp(camBlockY, minY, maxY);
        int cz = Math.clamp(camBlockZ, minZ, maxZ);

        if (cx == this.randomfps$lastClampedCamX
                && cy == this.randomfps$lastClampedCamY
                && cz == this.randomfps$lastClampedCamZ) {
            return false;
        }
        this.randomfps$lastClampedCamX = cx;
        this.randomfps$lastClampedCamY = cy;
        this.randomfps$lastClampedCamZ = cz;
        return true;
    }

    @Override
    public void randomfps$resetClampedCameraBlock() {
        this.randomfps$lastClampedCamX = Integer.MIN_VALUE;
        this.randomfps$lastClampedCamY = Integer.MIN_VALUE;
        this.randomfps$lastClampedCamZ = Integer.MIN_VALUE;
    }

    @Override
    public void randomfps$clearCachedBatches() {
        this.clearAllCachedBatches();
    }
}
