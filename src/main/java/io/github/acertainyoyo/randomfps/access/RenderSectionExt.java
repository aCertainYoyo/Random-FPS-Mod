package io.github.acertainyoyo.randomfps.access;

import io.github.acertainyoyo.randomfps.occlusion.SectionFaceBounds;

/**
 * Duck interface implemented on Sodium's {@code RenderSection} via {@code RenderSectionMixin}.
 */
public interface RenderSectionExt {
    SectionFaceBounds randomfps$getFaceBounds();

    void randomfps$setFaceBounds(SectionFaceBounds bounds);

    long randomfps$getBuiltCavityMask();

    void randomfps$setBuiltCavityMask(long mask);
}
