package io.github.acertainyoyo.randomfps.occlusion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoxelRaycasterTest {
    @Test
    void detectsWallOcclusionAndPinholeVisibility() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        // Create a solid wall at x = 10 spanning y = 60..75, z = 0..15
        for (int y = 60; y <= 75; y++) {
            for (int z = 0; z < 16; z++) {
                grid.updateBlock(10, y, z, true);
            }
        }

        // Mob behind wall at x = 14, y = 64..66, z = 8
        int behindWall = VoxelRaycaster.findVisibleBoxSample(
                grid, 5.5, 65.62, 8.5,
                13.7, 64.0, 7.7, 14.3, 65.9, 8.3,
                0.15, 128, -1
        );
        assertEquals(-1, behindWall, "Mob completely behind solid wall must be occluded");

        // Poke a 1x1 pinhole at (10, 65, 8)
        grid.updateBlock(10, 65, 8, false);
        int throughPinhole = VoxelRaycaster.findVisibleBoxSample(
                grid, 5.5, 65.5, 8.5,
                13.7, 64.0, 7.7, 14.3, 65.9, 8.3,
                0.15, 128, -1
        );
        assertTrue(throughPinhole >= 0, "Mob seen through 1x1 pinhole must be visible");
    }

    @Test
    void mobPeekingHeadOverWallRemainsVisible() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        // 1-block high wall at x = 10, y = 64, z = 0..15
        for (int z = 0; z < 16; z++) {
            grid.updateBlock(10, 64, z, true);
        }

        // Mob standing behind low wall: feet at 64.0, head at 65.95
        int sample = VoxelRaycaster.findVisibleBoxSample(
                grid, 5.5, 65.62, 8.5,
                12.7, 64.0, 7.7, 13.3, 65.95, 8.3,
                0.15, 128, -1
        );
        assertTrue(sample >= 0, "Mob whose head peeks above a 1-block wall must stay visible");
    }

    @Test
    void blockEntityInsideTargetVoxelDoesNotSelfOcclude() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        // Suppose target block itself is marked solid, with open air in front of it
        grid.updateBlock(12, 64, 8, true);
        assertTrue(VoxelRaycaster.hasLineOfSight(grid, 5.5, 65.5, 8.5, 12.5, 64.5, 8.5, 64));

        // Now place a solid wall in front of it at x = 9
        for (int y = 62; y <= 67; y++) {
            for (int z = 6; z <= 10; z++) {
                grid.updateBlock(9, y, z, true);
            }
        }
        assertFalse(VoxelRaycaster.hasLineOfSight(grid, 5.5, 65.5, 8.5, 12.5, 64.5, 8.5, 64));
    }
}
