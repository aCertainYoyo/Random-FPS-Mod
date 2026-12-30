package io.github.acertainyoyo.randomfps.mixin.sodium;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.access.RenderSectionExt;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.SectionFaceBounds;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RenderSection.class, remap = false)
public abstract class RenderSectionMixin implements RenderSectionExt {
    @Unique
    private volatile SectionFaceBounds randomfps$faceBounds;

    @Unique
    private volatile long randomfps$builtCavityMask = ~0L;

    @Override
    public SectionFaceBounds randomfps$getFaceBounds() {
        return this.randomfps$faceBounds;
    }

    @Override
    public void randomfps$setFaceBounds(SectionFaceBounds bounds) {
        this.randomfps$faceBounds = bounds;
    }

    @Override
    public long randomfps$getBuiltCavityMask() {
        return this.randomfps$builtCavityMask;
    }

    @Override
    public void randomfps$setBuiltCavityMask(long mask) {
        this.randomfps$builtCavityMask = mask;
    }

    @Inject(method = "getCurrentVisibility", at = @At("HEAD"), cancellable = true)
    private void randomfps$disableChunkFadeIn(CallbackInfoReturnable<Float> cir) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (cfg.enabled && cfg.fastChunkLoading && cfg.instantChunkLoading) {
            cir.setReturnValue(1.0f);
        }
    }

    @Inject(method = "delete", at = @At("HEAD"))
    private void randomfps$onDelete(CallbackInfo ci) {
        this.randomfps$faceBounds = null;
        this.randomfps$builtCavityMask = ~0L;
    }
}
