package io.github.acertainyoyo.randomfps.occlusion;

import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end verification of the signature benchmark scenario:
 * A superflat world with a giant underground cave packed with 10,000 mobs underneath a solid floor,
 * plus 50 visible mobs on the surface above.
 */
class SuperflatTenThousandMobsTest {
    private static SectionOcclusionData makeSolidLayerSection(int localY) {
        long[] bits = new long[64];
        int count = 0;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int idx = SectionOcclusionData.voxelIndex(x, localY, z);
                bits[idx >>> 6] |= (1L << (idx & 63));
                count++;
            }
        }
        return SectionOcclusionData.fromOpaqueBits(bits, count);
    }

    @Test
    void tenThousandUndergroundSuperflatCaveMobsAre100PercentCulledAndFast() {
        CullingEngine engine = new CullingEngine();
        RandomFpsConfig config = new RandomFpsConfig();
        VoxelOcclusionGrid grid = engine.getGrid();

        // World layout across 9x9 chunks (-4..+4 in X and Z):
        //   sy = 5 (y = 80..95): Open sky (ALL_AIR)
        //   sy = 4 (y = 64..79): Grass floor at y = 68 (ly = 4); upper surface air ly = 5..15;
        //                        intra-section cave ceiling air ly = 0..3!
        //   sy = 3 (y = 48..63): Giant hollow cave (ALL_AIR!) — the exact Sodium empty-section trap!
        //   sy = 2 (y = 32..47): Giant hollow cave (ALL_AIR!)
        //   sy = 1 (y = 16..31): Cave floor at y = 16 (ly = 0)
        SectionOcclusionData surfaceWithIntraCave = makeSolidLayerSection(4);
        SectionOcclusionData caveFloor = makeSolidLayerSection(0);

        for (int sx = -4; sx <= 4; sx++) {
            for (int sz = -4; sz <= 4; sz++) {
                grid.putSection(sx, 5, sz, SectionOcclusionData.ALL_AIR);
                grid.putSection(sx, 4, sz, surfaceWithIntraCave);
                grid.putSection(sx, 3, sz, SectionOcclusionData.ALL_AIR);
                grid.putSection(sx, 2, sz, SectionOcclusionData.ALL_AIR);
                grid.putSection(sx, 1, sz, caveFloor);
            }
        }

        // Camera standing on top of the grass floor at (8.5, 70.62, 8.5) (sy = 4, ly = 6)
        double camX = 8.5;
        double camY = 70.62;
        double camZ = 8.5;
        engine.beginFrame(camX, camY, camZ, false, config);

        // Simulate OcclusionCuller publishing ONLY camera-reachable sections:
        // Because ly=4 seals DOWN, ONLY sy=4 and sy=5 are reachable (never sy=3,2,1!).
        long camCavityMask = grid.computeCameraOriginCavityMask(camX, camY, camZ, CullingEngine.CAMERA_PROBE_MARGIN);
        VisibleSectionTracker.Builder builder = new VisibleSectionTracker.Builder(256, 0, 4, 0, camCavityMask);
        builder.markOrigin(0, 4, 0);
        for (int sx = -4; sx <= 4; sx++) {
            for (int sz = -4; sz <= 4; sz++) {
                builder.markVisible(sx, 5, sz, SectionOcclusionData.MASK_ALL);
                if (sx != 0 || sz != 0) {
                    // Neighbor sy=4 sections entered horizontally only from upper surface air -> still have
                    // horizontal incoming faces, so Tier 1 allows their surface cavity while Tier 3 raycast
                    // culls anything in their lower intra-section cave (ly=0..3)!
                    builder.markVisible(sx, 4, sz, SectionOcclusionData.MASK_UP);
                }
            }
        }
        engine.getVisibleSections().publish(builder.build());

        // Test 10,000 underground cave mobs spread across:
        // - 4,000 in hollow air sections (sy = 3, y = 50..60)
        // - 4,000 on cave floor (sy = 1, y = 17..19)
        // - 2,000 right under the grass floor inside the SAME chunk section (sy = 4, y = 64..66)!
        long startNanos = System.nanoTime();
        int visibleCaveMobs = 0;
        for (int i = 0; i < 10_000; i++) {
            double mx = -50.0 + ((i * 73) % 110);
            double mz = -50.0 + ((i * 137) % 110);
            double my;
            if (i < 4_000) {
                my = 50.0 + (i % 10);
            } else if (i < 8_000) {
                my = 17.0;
            } else {
                my = 64.2; // directly under the grass at y=68, inside sy=4!
            }
            boolean visible = engine.isEntityVisible(
                    1000 + i,
                    mx - 0.3, my, mz - 0.3,
                    mx + 0.3, my + 1.8, mz + 0.3,
                    config
            );
            if (visible) {
                visibleCaveMobs++;
            }
        }
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        assertEquals(0, visibleCaveMobs, "ALL 10,000 sealed underground cave mobs must be culled!");
        assertTrue(elapsedMs < 250, "10,000 mob visibility checks should be ultra-fast, took " + elapsedMs + "ms");

        // Verify 50 visible surface mobs standing on grass at y = 69 are ALL rendered!
        int visibleSurfaceMobs = 0;
        for (int i = 0; i < 50; i++) {
            double mx = -20.0 + (i * 0.9);
            double mz = 15.0 + ((i * 7) % 20);
            boolean visible = engine.isEntityVisible(
                    20_000 + i,
                    mx - 0.3, 69.0, mz - 0.3,
                    mx + 0.3, 70.8, mz + 0.3,
                    config
            );
            if (visible) {
                visibleSurfaceMobs++;
            }
        }
        assertEquals(50, visibleSurfaceMobs, "All 50 surface mobs must remain 100% visible");

        // Verify underground chests and cave particles are also 100% culled
        assertFalse(engine.isBlockEntityVisible(8, 65, 8, config), "Chest under grass floor must be culled");
        assertFalse(engine.isBlockEntityVisible(8, 17, 8, config), "Chest on deep cave floor must be culled");
        assertFalse(engine.isParticleVisible(8.5, 65.5, 8.5, config), "Cave particle under floor must be culled");
        assertFalse(engine.isParticleVisible(8.5, 55.0, 8.5, config), "Hollow cave particle must be culled");

        // Surface chest & surface particle remain visible
        assertTrue(engine.isBlockEntityVisible(12, 69, 12, config), "Surface chest must be visible");
        assertTrue(engine.isParticleVisible(12.5, 70.0, 12.5, config), "Surface particle must be visible");

        // Now break a hole right underneath the player at (8, 68, 8)
        assertTrue(grid.updateBlock(8, 68, 8, false));
        // Next frame detects camera cavity change so Sodium immediately rebuilds visibility graph!
        assertTrue(engine.beginFrame(camX, camY, camZ + 0.01, false, config)
                        || grid.computeCameraOriginOutgoingMask(camX, camY, camZ, CullingEngine.CAMERA_PROBE_MARGIN)
                        == SectionOcclusionData.MASK_ALL,
                "Opening the floor must immediately open DOWN cavity reachability");
        // And line of sight through the hole reaches a mob standing right below (8.5, 64.5, 8.5)!
        assertTrue(VoxelRaycaster.hasLineOfSight(grid, camX, camY, camZ, 8.5, 65.0, 8.5, 128));
    }
}
