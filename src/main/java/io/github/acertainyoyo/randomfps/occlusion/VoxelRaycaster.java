package io.github.acertainyoyo.randomfps.occlusion;

/**
 * Zero-allocation 3D Amanatides-Woo DDA voxel raycaster operating directly on
 * {@link VoxelOcclusionGrid}'s 64-long opaque bitsets.
 *
 * <p>Tests line-of-sight from the camera eye to entity/block-entity AABBs and particle points.
 * Because each section lookup is cached across consecutive steps inside the same 16x16x16 section
 * and rays immediately terminate on the first opaque voxel hit (typically step 1–3 for underground
 * or walled-off entities), visibility tests take ~30–150 nanoseconds.
 */
public final class VoxelRaycaster {
    public static final int SAMPLE_POINT_COUNT = 15;
    private static final double EPSILON = 1.0e-7;

    private VoxelRaycaster() {
    }

    /**
     * Checks whether a ray from {@code (startX, startY, startZ)} to {@code (endX, endY, endZ)}
     * reaches the target voxel without passing through any full opaque block.
     *
     * <p>The starting camera voxel and the exact destination voxel are exempt from self-occlusion
     * (so block entities seated inside a block position or mobs grazing a wall corner are never
     * falsely occluded).
     */
    public static boolean hasLineOfSight(
            VoxelOcclusionGrid grid,
            double startX, double startY, double startZ,
            double endX, double endY, double endZ,
            int maxSteps
    ) {
        int x = (int) Math.floor(startX);
        int y = (int) Math.floor(startY);
        int z = (int) Math.floor(startZ);

        int endBX = (int) Math.floor(endX);
        int endBY = (int) Math.floor(endY);
        int endBZ = (int) Math.floor(endZ);

        if (x == endBX && y == endBY && z == endBZ) {
            return true;
        }

        double dx = endX - startX;
        double dy = endY - startY;
        double dz = endZ - startZ;

        int stepX = dx > 0.0 ? 1 : (dx < 0.0 ? -1 : 0);
        int stepY = dy > 0.0 ? 1 : (dy < 0.0 ? -1 : 0);
        int stepZ = dz > 0.0 ? 1 : (dz < 0.0 ? -1 : 0);

        double absDx = Math.abs(dx);
        double absDy = Math.abs(dy);
        double absDz = Math.abs(dz);

        double tDeltaX = absDx > EPSILON ? 1.0 / absDx : Double.POSITIVE_INFINITY;
        double tDeltaY = absDy > EPSILON ? 1.0 / absDy : Double.POSITIVE_INFINITY;
        double tDeltaZ = absDz > EPSILON ? 1.0 / absDz : Double.POSITIVE_INFINITY;

        double tMaxX;
        if (stepX > 0) {
            tMaxX = ((x + 1.0) - startX) * tDeltaX;
        } else if (stepX < 0) {
            tMaxX = (startX - x) * tDeltaX;
        } else {
            tMaxX = Double.POSITIVE_INFINITY;
        }

        double tMaxY;
        if (stepY > 0) {
            tMaxY = ((y + 1.0) - startY) * tDeltaY;
        } else if (stepY < 0) {
            tMaxY = (startY - y) * tDeltaY;
        } else {
            tMaxY = Double.POSITIVE_INFINITY;
        }

        double tMaxZ;
        if (stepZ > 0) {
            tMaxZ = ((z + 1.0) - startZ) * tDeltaZ;
        } else if (stepZ < 0) {
            tMaxZ = (startZ - z) * tDeltaZ;
        } else {
            tMaxZ = Double.POSITIVE_INFINITY;
        }

        int cachedSX = Integer.MIN_VALUE;
        int cachedSY = Integer.MIN_VALUE;
        int cachedSZ = Integer.MIN_VALUE;
        SectionOcclusionData cachedSection = null;

        for (int i = 0; i < maxSteps; i++) {
            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                if (tMaxX > 1.0) {
                    return true;
                }
                x += stepX;
                tMaxX += tDeltaX;
            } else if (tMaxY <= tMaxZ) {
                if (tMaxY > 1.0) {
                    return true;
                }
                y += stepY;
                tMaxY += tDeltaY;
            } else {
                if (tMaxZ > 1.0) {
                    return true;
                }
                z += stepZ;
                tMaxZ += tDeltaZ;
            }

            if (x == endBX && y == endBY && z == endBZ) {
                return true;
            }

            int sx = x >> 4;
            int sy = y >> 4;
            int sz = z >> 4;
            if (sx != cachedSX || sy != cachedSY || sz != cachedSZ) {
                cachedSX = sx;
                cachedSY = sy;
                cachedSZ = sz;
                cachedSection = grid.getSection(sx, sy, sz);
            }

            if (cachedSection != null) {
                if (cachedSection.isAllSolid()) {
                    return false;
                }
                if (!cachedSection.isAllAir() && cachedSection.isOpaque(x & 15, y & 15, z & 15)) {
                    return false;
                }
            }
        }

        // Ray exceeded maxSteps without hitting an occluder: stay conservative.
        return true;
    }

    /**
     * Tests visibility of an axis-aligned bounding box (e.g. entity or block entity) using a
     * conservative multi-sample raycast (center, top-center, 8 corners, 5 remaining face centers).
     *
     * <p>If {@code hintPointIndex} is in {@code 0..14}, that sample point is tested FIRST so
     * already-visible entities succeed on ray #1.
     *
     * @return the sample point index ({@code 0..14}) that had clear line-of-sight, or {@code -1}
     *         if every sample point was occluded by solid blocks.
     */
    public static int findVisibleBoxSample(
            VoxelOcclusionGrid grid,
            double camX, double camY, double camZ,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            double margin,
            int maxDistanceBlocks,
            int hintPointIndex
    ) {
        double x0 = minX - margin;
        double y0 = minY - margin;
        double z0 = minZ - margin;
        double x1 = maxX + margin;
        double y1 = maxY + margin;
        double z1 = maxZ + margin;

        // Camera inside expanded AABB -> always visible
        if (camX >= x0 && camX <= x1 && camY >= y0 && camY <= y1 && camZ >= z0 && camZ <= z1) {
            return 0;
        }

        double cx = 0.5 * (x0 + x1);
        double cy = 0.5 * (y0 + y1);
        double cz = 0.5 * (z0 + z1);

        double distSq = (cx - camX) * (cx - camX) + (cy - camY) * (cy - camY) + (cz - camZ) * (cz - camZ);
        double maxDistSq = (double) maxDistanceBlocks * (double) maxDistanceBlocks;
        if (distSq > maxDistSq) {
            // Beyond configured raycast distance: fall back conservatively to section-level culling.
            return 0;
        }

        int maxSteps = maxDistanceBlocks * 3 + 8;

        if (hintPointIndex >= 0 && hintPointIndex < SAMPLE_POINT_COUNT) {
            if (testSamplePoint(grid, camX, camY, camZ, x0, y0, z0, x1, y1, z1, cx, cy, cz, hintPointIndex, maxSteps)) {
                return hintPointIndex;
            }
        }

        for (int i = 0; i < SAMPLE_POINT_COUNT; i++) {
            if (i == hintPointIndex) {
                continue;
            }
            if (testSamplePoint(grid, camX, camY, camZ, x0, y0, z0, x1, y1, z1, cx, cy, cz, i, maxSteps)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean testSamplePoint(
            VoxelOcclusionGrid grid,
            double camX, double camY, double camZ,
            double x0, double y0, double z0,
            double x1, double y1, double z1,
            double cx, double cy, double cz,
            int idx,
            int maxSteps
    ) {
        double tx;
        double ty;
        double tz;
        switch (idx) {
            case 0 -> { tx = cx; ty = cy; tz = cz; }       // center
            case 1 -> { tx = cx; ty = y1; tz = cz; }       // top center (head peeking)
            case 2 -> { tx = x0; ty = y1; tz = z0; }       // upper corners
            case 3 -> { tx = x1; ty = y1; tz = z0; }
            case 4 -> { tx = x0; ty = y1; tz = z1; }
            case 5 -> { tx = x1; ty = y1; tz = z1; }
            case 6 -> { tx = x0; ty = y0; tz = z0; }       // lower corners
            case 7 -> { tx = x1; ty = y0; tz = z0; }
            case 8 -> { tx = x0; ty = y0; tz = z1; }
            case 9 -> { tx = x1; ty = y0; tz = z1; }
            case 10 -> { tx = x0; ty = cy; tz = cz; }      // side/bottom face centers
            case 11 -> { tx = x1; ty = cy; tz = cz; }
            case 12 -> { tx = cx; ty = cy; tz = z0; }
            case 13 -> { tx = cx; ty = cy; tz = z1; }
            default -> { tx = cx; ty = y0; tz = cz; }
        }
        return hasLineOfSight(grid, camX, camY, camZ, tx, ty, tz, maxSteps);
    }
}
