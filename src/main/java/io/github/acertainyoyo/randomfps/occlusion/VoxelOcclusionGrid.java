package io.github.acertainyoyo.randomfps.occlusion;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.concurrent.locks.StampedLock;

/**
 * Thread-safe world-wide store of compact per-section voxel opacity & cavity data.
 *
 * <p>Uses {@link StampedLock} with optimistic reads on hot paths (render thread, entity extraction,
 * async Sodium {@code CullTask}, and chunk meshing workers) and copy-on-replace immutable
 * {@link SectionOcclusionData} snapshots.
 */
public final class VoxelOcclusionGrid {
    public static final int ALL_NEARBY_27 = (1 << 27) - 1;

    private final StampedLock lock = new StampedLock();
    private final Long2ObjectOpenHashMap<SectionOcclusionData> sections = new Long2ObjectOpenHashMap<>(4096);

    /**
     * Packs section coordinates identically to Minecraft's {@code SectionPos.asLong(x, y, z)}:
     * 22 bits X, 22 bits Z, 20 bits Y.
     */
    public static long packSectionKey(int sx, int sy, int sz) {
        long key = 0L;
        key |= ((long) sx & 0x3FFFFFL) << 42;
        key |= ((long) sy & 0xFFFFFL);
        key |= ((long) sz & 0x3FFFFFL) << 20;
        return key;
    }

    public static int unpackSectionX(long key) {
        return (int) (key >> 42);
    }

    public static int unpackSectionY(long key) {
        return (int) (key << 44 >> 44);
    }

    public static int unpackSectionZ(long key) {
        return (int) (key << 22 >> 42);
    }

    public SectionOcclusionData getSection(int sx, int sy, int sz) {
        return getSectionByKey(packSectionKey(sx, sy, sz));
    }

    public SectionOcclusionData getSectionByKey(long key) {
        long stamp = this.lock.tryOptimisticRead();
        if (stamp != 0L) {
            try {
                SectionOcclusionData data = this.sections.get(key);
                if (this.lock.validate(stamp)) {
                    return data;
                }
            } catch (ArrayIndexOutOfBoundsException ignored) {
                // Concurrent rehash during optimistic read; fall through to read lock.
            }
        }
        stamp = this.lock.readLock();
        try {
            return this.sections.get(key);
        } finally {
            this.lock.unlockRead(stamp);
        }
    }

    public void putSection(int sx, int sy, int sz, SectionOcclusionData data) {
        long key = packSectionKey(sx, sy, sz);
        long stamp = this.lock.writeLock();
        try {
            this.sections.put(key, data);
        } finally {
            this.lock.unlockWrite(stamp);
        }
    }

    public void removeSection(int sx, int sy, int sz) {
        long key = packSectionKey(sx, sy, sz);
        long stamp = this.lock.writeLock();
        try {
            this.sections.remove(key);
        } finally {
            this.lock.unlockWrite(stamp);
        }
    }

    public void clear() {
        long stamp = this.lock.writeLock();
        try {
            this.sections.clear();
        } finally {
            this.lock.unlockWrite(stamp);
        }
    }

    public int size() {
        long stamp = this.lock.readLock();
        try {
            return this.sections.size();
        } finally {
            this.lock.unlockRead(stamp);
        }
    }

    /**
     * Updates a single block's opacity in O(1) section lookup + single-section cavity refresh.
     *
     * @return {@code true} if the block's opacity actually changed.
     */
    public boolean updateBlock(int wx, int wy, int wz, boolean opaque) {
        int sx = wx >> 4;
        int sy = wy >> 4;
        int sz = wz >> 4;
        long key = packSectionKey(sx, sy, sz);

        long stamp = this.lock.writeLock();
        try {
            SectionOcclusionData current = this.sections.get(key);
            if (current == null) {
                if (!opaque) {
                    return false;
                }
                current = SectionOcclusionData.ALL_AIR;
            }
            SectionOcclusionData updated = current.withBlockUpdated(wx & 15, wy & 15, wz & 15, opaque);
            if (updated == current) {
                return false;
            }
            this.sections.put(key, updated);
            return true;
        } finally {
            this.lock.unlockWrite(stamp);
        }
    }

    /**
     * Returns whether the world block {@code (wx, wy, wz)} is a full opaque occluder.
     * Unloaded sections conservatively return {@code false}.
     */
    public boolean isOpaque(int wx, int wy, int wz) {
        SectionOcclusionData data = getSection(wx >> 4, wy >> 4, wz >> 4);
        return data != null && data.isOpaque(wx & 15, wy & 15, wz & 15);
    }

    /**
     * Computes the exact 6-bit outgoing {@code GraphDirection} face mask for the camera's
     * origin section. Returns {@code SectionOcclusionData.MASK_ALL} if the section is unloaded
     * or the camera is inside a solid block (conservative fallback).
     */
    public int computeCameraOriginOutgoingMask(double camX, double camY, double camZ, double probeMargin) {
        int sx = ((int) Math.floor(camX)) >> 4;
        int sy = ((int) Math.floor(camY)) >> 4;
        int sz = ((int) Math.floor(camZ)) >> 4;
        SectionOcclusionData origin = getSection(sx, sy, sz);
        if (origin == null) {
            return SectionOcclusionData.MASK_ALL;
        }
        double localX = camX - (sx << 4);
        double localY = camY - (sy << 4);
        double localZ = camZ - (sz << 4);
        int mask = origin.computeCameraOutgoingMask(localX, localY, localZ, probeMargin);
        return mask < 0 ? SectionOcclusionData.MASK_ALL : mask;
    }

    /**
     * Computes the 64-bit mask of cavities inside the camera's origin section that contain
     * the camera eye / probe box.
     */
    public long computeCameraOriginCavityMask(double camX, double camY, double camZ, double probeMargin) {
        int sx = ((int) Math.floor(camX)) >> 4;
        int sy = ((int) Math.floor(camY)) >> 4;
        int sz = ((int) Math.floor(camZ)) >> 4;
        SectionOcclusionData origin = getSection(sx, sy, sz);
        if (origin == null) {
            return ~0L;
        }
        double localX = camX - (sx << 4);
        double localY = camY - (sy << 4);
        double localZ = camZ - (sz << 4);
        return origin.computeCameraCavityMask(localX, localY, localZ, probeMargin);
    }

    public static int nearbyBitIndex(int dx, int dy, int dz) {
        return ((dy + 1) * 9) + ((dz + 1) * 3) + (dx + 1);
    }

    /**
     * Computes a 27-bit reachability mask for the 3x3x3 section cube centered at the camera's
     * origin section {@code (cx, cy, cz)}.
     *
     * <p>A neighbor section is marked reachable iff a continuous path of non-opaque voxels
     * starting from the camera's exact air cavity reaches the boundary face adjacent to that
     * neighbor. Crucially, a neighbor whose shared boundary row is solid (e.g., the top grass
     * row at {@code y = 63} of section {@code cy - 1} when standing at {@code y = 64}) IS still
     * marked reachable so the surface floor renders — whereas if the solid floor is at
     * {@code y = 64} (inside {@code cy}), the camera cavity never reaches {@code cy}'s DOWN face
     * and ALL 9 underground sections at {@code dy = -1} are excluded!
     */
    public int computeNearbyReachabilityMask(double camX, double camY, double camZ, double probeMargin) {
        int cx = ((int) Math.floor(camX)) >> 4;
        int cy = ((int) Math.floor(camY)) >> 4;
        int cz = ((int) Math.floor(camZ)) >> 4;

        SectionOcclusionData origin = getSection(cx, cy, cz);
        if (origin == null) {
            return ALL_NEARBY_27;
        }

        double localX = camX - (cx << 4);
        double localY = camY - (cy << 4);
        double localZ = camZ - (cz << 4);
        int originOut = origin.computeCameraOutgoingMask(localX, localY, localZ, probeMargin);
        if (originOut < 0) {
            // Camera is embedded inside solid blocks (e.g., suffocating/spectator): stay conservative.
            return ALL_NEARBY_27;
        }

        int[] incomingMask = new int[27];
        int reachable = 1 << nearbyBitIndex(0, 0, 0);
        incomingMask[nearbyBitIndex(0, 0, 0)] = SectionOcclusionData.MASK_ALL;

        // Pass 1: 6 face-adjacent neighbors of origin (Manhattan distance 1)
        final int[] dirDx = {0, 0, 0, 0, -1, 1};
        final int[] dirDy = {-1, 1, 0, 0, 0, 0};
        final int[] dirDz = {0, 0, -1, 1, 0, 0};

        int[] outFaceCache = new int[27];

        for (int dir = 0; dir < 6; dir++) {
            if ((originOut & (1 << dir)) != 0) {
                int dx = dirDx[dir];
                int dy = dirDy[dir];
                int dz = dirDz[dir];
                int idx = nearbyBitIndex(dx, dy, dz);
                reachable |= (1 << idx);
                int entryFace = 1 << SectionOcclusionData.oppositeDirection(dir);
                incomingMask[idx] |= entryFace;
            }
        }

        // Pass 2: 12 edge-adjacent neighbors (Manhattan distance 2) propagated strictly outward
        // from reachable distance-1 face neighbors through open cavities.
        for (int dir = 0; dir < 6; dir++) {
            int dx = dirDx[dir];
            int dy = dirDy[dir];
            int dz = dirDz[dir];
            int idx = nearbyBitIndex(dx, dy, dz);
            int entry = incomingMask[idx];
            if (entry == 0) {
                continue;
            }
            int outgoing = getSectionOutgoingMask(cx + dx, cy + dy, cz + dz, entry);
            outFaceCache[idx] = outgoing;
            if (outgoing == 0) {
                continue;
            }

            for (int dir2 = 0; dir2 < 6; dir2++) {
                if ((outgoing & (1 << dir2)) == 0) {
                    continue;
                }
                int nx = dx + dirDx[dir2];
                int ny = dy + dirDy[dir2];
                int nz = dz + dirDz[dir2];
                if (Math.abs(nx) > 1 || Math.abs(ny) > 1 || Math.abs(nz) > 1) {
                    continue;
                }
                if (Math.abs(nx) + Math.abs(ny) + Math.abs(nz) != 2) {
                    continue;
                }
                int nIdx = nearbyBitIndex(nx, ny, nz);
                reachable |= (1 << nIdx);
                incomingMask[nIdx] |= (1 << SectionOcclusionData.oppositeDirection(dir2));
            }
        }

        // Pass 3: 8 corner-adjacent neighbors (Manhattan distance 3) propagated strictly outward
        // from reachable distance-2 edge neighbors.
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 2) {
                        continue;
                    }
                    int idx = nearbyBitIndex(dx, dy, dz);
                    int entry = incomingMask[idx];
                    if (entry == 0) {
                        continue;
                    }
                    int outgoing = getSectionOutgoingMask(cx + dx, cy + dy, cz + dz, entry);
                    if (outgoing == 0) {
                        continue;
                    }
                    for (int dir3 = 0; dir3 < 6; dir3++) {
                        if ((outgoing & (1 << dir3)) == 0) {
                            continue;
                        }
                        int nx = dx + dirDx[dir3];
                        int ny = dy + dirDy[dir3];
                        int nz = dz + dirDz[dir3];
                        if (Math.abs(nx) == 1 && Math.abs(ny) == 1 && Math.abs(nz) == 1) {
                            reachable |= (1 << nearbyBitIndex(nx, ny, nz));
                        }
                    }
                }
            }
        }

        return reachable;
    }

    private int getSectionOutgoingMask(int sx, int sy, int sz, int entryFaceMask) {
        SectionOcclusionData data = getSection(sx, sy, sz);
        if (data == null) {
            return SectionOcclusionData.MASK_ALL;
        }
        return data.getOutgoingFacesFromEntryFace(entryFaceMask);
    }
}
