package io.github.acertainyoyo.randomfps.occlusion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoxelOcclusionGridTest {
    private static SectionOcclusionData makeFloorSection(int floorLocalY) {
        long[] bits = new long[64];
        int count = 0;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int idx = SectionOcclusionData.voxelIndex(x, floorLocalY, z);
                bits[idx >>> 6] |= (1L << (idx & 63));
                count++;
            }
        }
        return SectionOcclusionData.fromOpaqueBits(bits, count);
    }

    @Test
    void superflatFloorAtY64BlocksAllNineCaveSectionsBelowInNearbyMask() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        SectionOcclusionData floorAtY0 = makeFloorSection(0);

        for (int sx = -1; sx <= 1; sx++) {
            for (int sz = -1; sz <= 1; sz++) {
                grid.putSection(sx, 5, sz, SectionOcclusionData.ALL_AIR);
                grid.putSection(sx, 4, sz, floorAtY0);             // y = 64 is solid grass
                grid.putSection(sx, 3, sz, SectionOcclusionData.ALL_AIR); // giant cave below
            }
        }

        int mask = grid.computeNearbyReachabilityMask(8.5, 65.62, 8.5, 0.18);

        // ALL 9 sections below (dy = -1) must be excluded!
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int bit = 1 << VoxelOcclusionGrid.nearbyBitIndex(dx, -1, dz);
                assertEquals(0, mask & bit,
                        "Cave section (" + dx + ", -1, " + dz + ") should NOT be reachable through solid floor");
            }
        }

        // Surface & sky sections (dy = 0, +1) must remain reachable!
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int bit = 1 << VoxelOcclusionGrid.nearbyBitIndex(dx, dy, dz);
                    assertNotEquals(0, mask & bit,
                            "Open section (" + dx + ", " + dy + ", " + dz + ") must be reachable");
                }
            }
        }
    }

    @Test
    void superflatFloorAtY63KeepsTopFloorSectionReachableSoFloorRenders() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        SectionOcclusionData floorAtTop = makeFloorSection(15); // y = 63

        for (int sx = -1; sx <= 1; sx++) {
            for (int sz = -1; sz <= 1; sz++) {
                grid.putSection(sx, 4, sz, SectionOcclusionData.ALL_AIR);
                grid.putSection(sx, 3, sz, floorAtTop); // grass at ly=15, cave at ly=0..14
            }
        }

        int mask = grid.computeNearbyReachabilityMask(8.5, 64.62, 8.5, 0.18);

        // Because the camera at y=64.62 is in air right above y=63, (0,-1,0) MUST be reachable
        // so the top grass faces at y=63 render!
        assertNotEquals(0, mask & (1 << VoxelOcclusionGrid.nearbyBitIndex(0, -1, 0)));
        // Yet entering section (0, 3, 0) from UP yields 0 outgoing faces (solid top seals cave below!)
        assertEquals(0, floorAtTop.getOutgoingFacesFromEntryFace(SectionOcclusionData.MASK_UP));
    }

    @Test
    void sealedRoomBlocksAllTwentySixNeighborSections() {
        VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
        long[] bits = new long[64];
        int count = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    boolean shell = x == 0 || x == 15 || y == 0 || y == 15 || z == 0 || z == 15;
                    if (shell) {
                        int idx = SectionOcclusionData.voxelIndex(x, y, z);
                        bits[idx >>> 6] |= (1L << (idx & 63));
                        count++;
                    }
                }
            }
        }
        grid.putSection(0, 4, 0, SectionOcclusionData.fromOpaqueBits(bits, count));
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    grid.putSection(dx, 4 + dy, dz, SectionOcclusionData.ALL_AIR);
                }
            }
        }

        int mask = grid.computeNearbyReachabilityMask(8.5, 72.5, 8.5, 0.18);
        assertEquals(1 << VoxelOcclusionGrid.nearbyBitIndex(0, 0, 0), mask,
                "Sealed room must block all 26 surrounding sections");

        // Poke a 1x1 window on the EAST wall (x=15, y=72, z=8): east neighbor opens immediately!
        assertTrue(grid.updateBlock(15, 72, 8, false));
        int maskAfterWindow = grid.computeNearbyReachabilityMask(8.5, 72.5, 8.5, 0.18);
        assertNotEquals(0, maskAfterWindow & (1 << VoxelOcclusionGrid.nearbyBitIndex(1, 0, 0)));
        assertEquals(0, maskAfterWindow & (1 << VoxelOcclusionGrid.nearbyBitIndex(-1, 0, 0)));
    }
}
