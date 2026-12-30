package io.github.acertainyoyo.randomfps.occlusion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SectionOcclusionDataTest {
    private static long[] emptyBits() {
        return new long[64];
    }

    private static void setSolid(long[] bits, int lx, int ly, int lz) {
        int idx = SectionOcclusionData.voxelIndex(lx, ly, lz);
        bits[idx >>> 6] |= (1L << (idx & 63));
    }

    private static int countBits(long[] bits) {
        int total = 0;
        for (long w : bits) {
            total += Long.bitCount(w);
        }
        return total;
    }

    @Test
    void allAirAndAllSolidSingletons() {
        assertSame(SectionOcclusionData.ALL_AIR, SectionOcclusionData.fromOpaqueBits(emptyBits(), 0));
        assertTrue(SectionOcclusionData.ALL_AIR.isAllAir());
        assertEquals(SectionOcclusionData.MASK_ALL, SectionOcclusionData.ALL_AIR.getCavityFaceMask(1));

        long[] full = new long[64];
        java.util.Arrays.fill(full, -1L);
        assertSame(SectionOcclusionData.ALL_SOLID, SectionOcclusionData.fromOpaqueBits(full, 4096));
        assertTrue(SectionOcclusionData.ALL_SOLID.isAllSolid());
        assertEquals(0, SectionOcclusionData.ALL_SOLID.getCavityCount());
    }

    @Test
    void solidFloorAtLocalY0SealsDownFaceFromCameraAbove() {
        long[] bits = emptyBits();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                setSolid(bits, x, 0, z);
            }
        }
        SectionOcclusionData data = SectionOcclusionData.fromOpaqueBits(bits, countBits(bits));

        assertTrue(data.isLayerSolid(0));
        assertFalse(data.isLayerSolid(1));
        assertEquals(1, data.getCavityCount());

        int out = data.computeCameraOutgoingMask(8.5, 2.62, 8.5, 0.18);
        assertEquals(0, out & SectionOcclusionData.MASK_DOWN, "Solid floor at ly=0 must seal DOWN");
        assertNotEquals(0, out & SectionOcclusionData.MASK_UP);
        assertNotEquals(0, out & SectionOcclusionData.MASK_NORTH);
        assertNotEquals(0, out & SectionOcclusionData.MASK_SOUTH);
        assertNotEquals(0, out & SectionOcclusionData.MASK_WEST);
        assertNotEquals(0, out & SectionOcclusionData.MASK_EAST);
    }

    @Test
    void midSectionFloorSplitsIntoTwoCavitiesAndHoleMergesThem() {
        long[] bits = emptyBits();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                setSolid(bits, x, 6, z);
            }
        }
        SectionOcclusionData data = SectionOcclusionData.fromOpaqueBits(bits, countBits(bits));

        assertEquals(2, data.getCavityCount());
        assertTrue(data.hasMultipleCavities());

        int caveCavity = data.getCavityId(8, 2, 8);
        int surfaceCavity = data.getCavityId(8, 8, 8);
        assertNotEquals(0, caveCavity);
        assertNotEquals(0, surfaceCavity);
        assertNotEquals(caveCavity, surfaceCavity);

        assertEquals(0, data.getCavityFaceMask(surfaceCavity) & SectionOcclusionData.MASK_DOWN);
        assertEquals(0, data.getCavityFaceMask(caveCavity) & SectionOcclusionData.MASK_UP);

        int camOutAbove = data.computeCameraOutgoingMask(8.5, 8.62, 8.5, 0.18);
        assertEquals(0, camOutAbove & SectionOcclusionData.MASK_DOWN);
        assertNotEquals(0, camOutAbove & SectionOcclusionData.MASK_UP);

        // Break a 1x1 hole at (8, 6, 8): cavities must merge immediately!
        SectionOcclusionData opened = data.withBlockUpdated(8, 6, 8, false);
        assertEquals(1, opened.getCavityCount());
        int camOutOpened = opened.computeCameraOutgoingMask(8.5, 8.62, 8.5, 0.18);
        assertEquals(SectionOcclusionData.MASK_ALL, camOutOpened);
    }

    @Test
    void completelyEnclosedInternalAirBubbleHasZeroFaceMask() {
        long[] bits = new long[64];
        java.util.Arrays.fill(bits, -1L);
        // Carve a 3x3x3 pocket in the middle (6..8, 6..8, 6..8)
        for (int y = 6; y <= 8; y++) {
            for (int z = 6; z <= 8; z++) {
                for (int x = 6; x <= 8; x++) {
                    int idx = SectionOcclusionData.voxelIndex(x, y, z);
                    bits[idx >>> 6] &= ~(1L << (idx & 63));
                }
            }
        }
        SectionOcclusionData data = SectionOcclusionData.fromOpaqueBits(bits, countBits(bits));
        assertEquals(1, data.getCavityCount());
        int bubbleId = data.getCavityId(7, 7, 7);
        assertTrue(data.isCavitySealedInternal(bubbleId));
        assertEquals(0, data.getCavityFaceMask(bubbleId));
    }

    @Test
    void cameraEmbeddedInsideSolidRockFallsBackConservatively() {
        assertEquals(-1, SectionOcclusionData.ALL_SOLID.computeCameraOutgoingMask(8.5, 8.5, 8.5, 0.18));
    }

    @Test
    void mixedSectionsDeferCavityBfsLazilyAndInsertRapidlyIntoShardedGrid() {
        long[] bits = emptyBits();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                setSolid(bits, x, 3, z);
            }
        }
        int solidCount = countBits(bits);

        SectionOcclusionData lazy = SectionOcclusionData.fromOpaqueBits(bits, solidCount);
        assertFalse(lazy.isCavityPartitionComputed(), "Mixed section must NOT run eager 4096-voxel BFS on construction");
        assertTrue(lazy.hasSolidHorizontalLayer());
        assertTrue(lazy.isOpaque(8, 3, 8));
        assertFalse(lazy.isCavityPartitionComputed(), "Bitset opacity queries must NOT trigger BFS");

        // Trigger lazy cavity partition on demand
        assertTrue(lazy.hasMultipleCavities());
        assertTrue(lazy.isCavityPartitionComputed());

        // Stress test: building & inserting 5,000 mixed sections into 64-shard grid must take only a few ms!
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        long start = System.nanoTime();
        for (int i = 0; i < 5_000; i++) {
            grid.putSection(i & 63, (i >> 6) & 15, (i >> 10) & 63, SectionOcclusionData.fromOpaqueBits(bits, solidCount));
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(5_000, grid.size());
        assertTrue(elapsedMs < 200, "5,000 lazy section builds + grid inserts should be ultra-fast, took " + elapsedMs + "ms");
    }

    @Test
    void sparseSectionsUnderSixOpaqueBlocksNeverRunBfs() {
        long[] bits = emptyBits();
        setSolid(bits, 1, 1, 1);
        setSolid(bits, 5, 5, 5);
        setSolid(bits, 10, 10, 10);
        SectionOcclusionData sparse = SectionOcclusionData.fromOpaqueBits(bits, 3);
        assertFalse(sparse.hasMultipleCavities());
        assertEquals(SectionOcclusionData.MASK_ALL, sparse.computeCameraOutgoingMask(8.5, 8.5, 8.5, 0.18));
    }
}
