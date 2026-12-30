package io.github.acertainyoyo.randomfps.occlusion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MeshingThreadContextTest {
    @Test
    void skipsSealedUndergroundCaveCavityFacesAndMarksUnbuiltBit() {
        // Section at origin (0, 48, 0): grass floor at ly=15 (y=63), giant cave at ly=0..14 (y=48..62)
        long[] bits = new long[64];
        int count = 0;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int idx = SectionOcclusionData.voxelIndex(x, 15, z);
                bits[idx >>> 6] |= (1L << (idx & 63));
                count++;
            }
        }
        SectionOcclusionData data = SectionOcclusionData.fromOpaqueBits(bits, count);
        int caveCavityId = data.getCavityId(8, 10, 8);
        assertTrue(caveCavityId > 0);

        // Entered ONLY from UP -> reachable cavity mask is 0 (cave at ly=0..14 does not touch UP)
        long reachable = data.computeReachableCavityMask(SectionOcclusionData.MASK_UP);
        assertEquals(0L, reachable);

        MeshingThreadContext ctx = MeshingThreadContext.get();
        ctx.begin(0, 48, 0, data, reachable, true);
        try {
            // Grass top face looks into (8, 64, 8) which is OUTSIDE the section (+Y) -> MUST NOT skip!
            assertFalse(ctx.shouldSkipFaceIntoNeighbor(8, 64, 8), "Top grass face must be meshed");

            // Grass bottom face looks into (8, 62, 8) inside unreachable cave cavity -> SKIP!
            assertTrue(ctx.shouldSkipFaceIntoNeighbor(8, 62, 8), "Underside face facing sealed cave must be skipped");

            // Cave wall face inside ly=0..14 -> SKIP!
            assertTrue(ctx.shouldSkipFaceIntoNeighbor(8, 55, 8), "Cave block face must be skipped");

            // Built cavity mask must have caveCavityId's bit cleared so RenderSectionManager knows
            // to rebuild this section the instant the cave becomes reachable!
            long builtMask = ctx.getBuiltCavityMask();
            assertEquals(0L, builtMask & (1L << caveCavityId));
        } finally {
            ctx.end();
        }
    }

    @Test
    void skipsInternalAirBubbleWithoutNeedingDynamicRebuild() {
        long[] bits = new long[64];
        java.util.Arrays.fill(bits, -1L);
        int bubbleIdx = SectionOcclusionData.voxelIndex(8, 8, 8);
        bits[bubbleIdx >>> 6] &= ~(1L << (bubbleIdx & 63));
        SectionOcclusionData data = SectionOcclusionData.fromOpaqueBits(bits, 4095);

        MeshingThreadContext ctx = MeshingThreadContext.get();
        ctx.begin(0, 0, 0, data, ~0L, true);
        try {
            assertTrue(ctx.shouldSkipFaceIntoNeighbor(8, 8, 8), "Internal 1x1x1 rock bubble face must be skipped");
            // Because internal bubbles can only open via a block break (which already triggers rebuild),
            // builtCavityMask stays ~0L (no polling needed!).
            assertEquals(~0L, ctx.getBuiltCavityMask());
        } finally {
            ctx.end();
        }
    }

    @Test
    void capturesOpaqueBitsetOnWorkerThreadForFree() {
        MeshingThreadContext ctx = MeshingThreadContext.get();
        ctx.begin(0, 64, 0, null, ~0L, false);
        try {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    ctx.recordOpaqueVoxel(x, 0, z);
                }
            }
            SectionOcclusionData captured = ctx.finishOpaqueData();
            assertEquals(256, captured.getOpaqueCount());
            assertTrue(captured.isLayerSolid(0));
            assertFalse(captured.isCavityPartitionComputed(), "Worker-captured data must remain lazy");
            assertEquals(0, captured.computeCameraOutgoingMask(8.5, 2.62, 8.5, 0.18) & SectionOcclusionData.MASK_DOWN);
        } finally {
            ctx.end();
        }
    }
}
