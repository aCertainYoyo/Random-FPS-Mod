package io.github.acertainyoyo.randomfps.occlusion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SectionFaceBoundsTest {
    @Test
    void standingOnFlatFloorCullsUndersideNegYFacesCompletely() {
        SectionFaceBounds.Builder builder = new SectionFaceBounds.Builder();
        // Flat floor layer at local y = 0..1: top faces at y=1.0, bottom faces at y=0.0
        builder.recordQuad(SectionFaceBounds.FACING_POS_Y, 0, 1, 0, 16, 1, 0, 16, 1, 16, 0, 1, 16);
        builder.recordQuad(SectionFaceBounds.FACING_NEG_Y, 0, 0, 0, 16, 0, 0, 16, 0, 16, 0, 0, 16);

        SectionFaceBounds bounds = builder.build();

        // Camera standing on floor: eye at local y = 2.62
        int visibleAbove = bounds.computeVisibleFaceMask(8.5, 2.62, 8.5);
        assertNotEquals(0, visibleAbove & (1 << SectionFaceBounds.FACING_POS_Y), "Top face must be visible");
        assertEquals(0, visibleAbove & (1 << SectionFaceBounds.FACING_NEG_Y), "Underside face must be culled");

        // Camera below floor looking up: eye at local y = -0.5
        int visibleBelow = bounds.computeVisibleFaceMask(8.5, -0.5, 8.5);
        assertEquals(0, visibleBelow & (1 << SectionFaceBounds.FACING_POS_Y), "Top face must be culled from below");
        assertNotEquals(0, visibleBelow & (1 << SectionFaceBounds.FACING_NEG_Y), "Underside face must be visible from below");
    }

    @Test
    void singleBlockBackFacesAreCulledBasedOnCameraSide() {
        SectionFaceBounds.Builder builder = new SectionFaceBounds.Builder();
        // Single cube at local (8..9, 4..5, 8..9)
        builder.recordQuad(SectionFaceBounds.FACING_POS_X, 9, 4, 8, 9, 5, 8, 9, 5, 9, 9, 4, 9);
        builder.recordQuad(SectionFaceBounds.FACING_NEG_X, 8, 4, 8, 8, 5, 8, 8, 5, 9, 8, 4, 9);
        builder.recordQuad(SectionFaceBounds.FACING_POS_Y, 8, 5, 8, 9, 5, 8, 9, 5, 9, 8, 5, 9);
        builder.recordQuad(SectionFaceBounds.FACING_NEG_Y, 8, 4, 8, 9, 4, 8, 9, 4, 9, 8, 4, 9);
        builder.recordQuad(SectionFaceBounds.FACING_POS_Z, 8, 4, 9, 9, 4, 9, 9, 5, 9, 8, 5, 9);
        builder.recordQuad(SectionFaceBounds.FACING_NEG_Z, 8, 4, 8, 9, 4, 8, 9, 5, 8, 8, 5, 8);
        SectionFaceBounds bounds = builder.build();

        // Standing to the west-above-north at (4.5, 7.0, 4.5):
        // Should see NEG_X, POS_Y, NEG_Z and CULL POS_X, NEG_Y, POS_Z!
        int mask = bounds.computeVisibleFaceMask(4.5, 7.0, 4.5);
        assertNotEquals(0, mask & (1 << SectionFaceBounds.FACING_NEG_X));
        assertNotEquals(0, mask & (1 << SectionFaceBounds.FACING_POS_Y));
        assertNotEquals(0, mask & (1 << SectionFaceBounds.FACING_NEG_Z));
        assertEquals(0, mask & (1 << SectionFaceBounds.FACING_POS_X));
        assertEquals(0, mask & (1 << SectionFaceBounds.FACING_NEG_Y));
        assertEquals(0, mask & (1 << SectionFaceBounds.FACING_POS_Z));
    }
}
