package io.github.acertainyoyo.randomfps.occlusion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkDistancePolicyTest {
    @Test
    void keepRadiusPreservesRenderDistanceAndOneNeighborBorder() {
        assertEquals(13, ChunkDistancePolicy.computeClientStorageKeepRadius(12));
        assertEquals(3, ChunkDistancePolicy.computeClientStorageKeepRadius(2));
        assertEquals(3, ChunkDistancePolicy.computeClientStorageKeepRadius(0));

        // Center (10, -5), render distance 12 -> keepRadius = 13
        assertFalse(ChunkDistancePolicy.shouldEvictClientChunk(10, -5, 10, -5, 12));
        assertFalse(ChunkDistancePolicy.shouldEvictClientChunk(22, -5, 10, -5, 12)); // dist 12 (visible edge)
        assertFalse(ChunkDistancePolicy.shouldEvictClientChunk(23, -5, 10, -5, 12)); // dist 13 (3x3 border)
        assertTrue(ChunkDistancePolicy.shouldEvictClientChunk(24, -5, 10, -5, 12));  // dist 14 -> evict!
        assertTrue(ChunkDistancePolicy.shouldEvictClientChunk(10, 9, 10, -5, 12));   // dist 14 -> evict!
        assertTrue(ChunkDistancePolicy.shouldEvictClientChunk(-4, -19, 10, -5, 12)); // dist 14 -> evict!
    }

    @Test
    void voxelOcclusionGridPurgesOutOfRangeChunksImmediately() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        // Populate chunks across X = -20..20, Z = 0, Y = 0..3
        for (int cx = -20; cx <= 20; cx++) {
            for (int sy = 0; sy < 4; sy++) {
                grid.putSection(cx, sy, 0, SectionOcclusionData.ALL_SOLID);
            }
        }
        assertEquals(41 * 4, grid.size());

        // Player at chunk (0, 0) with keepRadius = 9 (render distance 8)
        int removed = grid.purgeOutsideChunkRadius(0, 0, 9);
        // Chunks -20..-10 (11) and 10..20 (11) -> 22 chunks * 4 sections = 88 sections removed
        assertEquals(22 * 4, removed);
        assertEquals(19 * 4, grid.size());

        // In-range chunks remain intact; out-of-range chunks are gone immediately
        assertNotNull(grid.getSection(9, 0, 0));
        assertNotNull(grid.getSection(-9, 3, 0));
        assertNull(grid.getSection(10, 0, 0));
        assertNull(grid.getSection(-10, 0, 0));
    }

    @Test
    void instantChunkLoadingExpandsUploadAndWorkerBudgets() {
        long baseUploadNanos = 10_000_000L; // 10 ms
        assertEquals(
                ChunkDistancePolicy.INSTANT_UPLOAD_DURATION_BUDGET_NANOS,
                ChunkDistancePolicy.computeUploadDurationBudgetNanos(baseUploadNanos, true, true, 4)
        );
        assertEquals(
                20_000_000L,
                ChunkDistancePolicy.computeUploadDurationBudgetNanos(baseUploadNanos, true, false, 4)
        );
        assertEquals(
                baseUploadNanos,
                ChunkDistancePolicy.computeUploadDurationBudgetNanos(baseUploadNanos, false, true, 4)
        );

        long baseUploadBytes = 25_600_000L;
        assertEquals(
                ChunkDistancePolicy.INSTANT_UPLOAD_SIZE_BUDGET_BYTES,
                ChunkDistancePolicy.computeUploadSizeBudgetBytes(baseUploadBytes, true, true)
        );
        assertEquals(
                baseUploadBytes,
                ChunkDistancePolicy.computeUploadSizeBudgetBytes(baseUploadBytes, true, false)
        );

        long frameNanos = 8_000_000L; // 125 FPS
        assertTrue(
                ChunkDistancePolicy.computeWorkerLookaheadNanos(frameNanos, true, true, 4)
                        >= ChunkDistancePolicy.INSTANT_WORKER_LOOKAHEAD_NANOS
        );
        assertEquals(
                32_000_000L,
                ChunkDistancePolicy.computeWorkerLookaheadNanos(frameNanos, true, false, 4)
        );
    }
}
