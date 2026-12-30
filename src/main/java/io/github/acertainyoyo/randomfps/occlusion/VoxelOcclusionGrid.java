package io.github.acertainyoyo.randomfps.occlusion;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;

import java.util.concurrent.locks.StampedLock;

/**
 * 64-shard striped thread-safe store of compact per-section voxel opacity &amp; lazy cavity data.
 *
 * <p>Sharding eliminates lock contention across Sodium's multi-threaded {@code ChunkBuilder}
 * worker pool, async {@code CullTask}, and main render thread during rapid chunk loading.
 */
public final class VoxelOcclusionGrid {
    public static final int ALL_NEARBY_27 = (1 << 27) - 1;
    private static final int SHARD_COUNT = 64;
    private static final int SHARD_MASK = SHARD_COUNT - 1;

    private final Shard[] shards = new Shard[SHARD_COUNT];

    public VoxelOcclusionGrid() {
        for (int i = 0; i < SHARD_COUNT; i++) {
            this.shards[i] = new Shard();
        }
    }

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

    private Shard shardFor(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return this.shards[(int) ((h ^ (h >>> 32)) & SHARD_MASK)];
    }

    public SectionOcclusionData getSection(int sx, int sy, int sz) {
        return getSectionByKey(packSectionKey(sx, sy, sz));
    }

    public SectionOcclusionData getSectionByKey(long key) {
        return shardFor(key).get(key);
    }

    public void putSection(int sx, int sy, int sz, SectionOcclusionData data) {
        long key = packSectionKey(sx, sy, sz);
        shardFor(key).put(key, data);
    }

    public void removeSection(int sx, int sy, int sz) {
        long key = packSectionKey(sx, sy, sz);
        shardFor(key).remove(key);
    }

    /**
     * Immediately removes all cached occlusion sections strictly outside the Chebyshev chunk
     * radius {@code maxChunkRadius} around {@code (centerX, centerZ)}.
     *
     * @return number of sections removed
     */
    public int purgeOutsideChunkRadius(int centerX, int centerZ, int maxChunkRadius) {
        int removed = 0;
        for (Shard shard : this.shards) {
            removed += shard.purgeOutsideChunkRadius(centerX, centerZ, maxChunkRadius);
        }
        return removed;
    }

    public void clear() {
        for (Shard shard : this.shards) {
            shard.clear();
        }
    }

    public int size() {
        int total = 0;
        for (Shard shard : this.shards) {
            total += shard.size();
        }
        return total;
    }

    /**
     * Updates a single block's opacity in O(1) (~50 ns, zero eager BFS).
     *
     * @return {@code true} if the block's opacity actually changed.
     */
    public boolean updateBlock(int wx, int wy, int wz, boolean opaque) {
        long key = packSectionKey(wx >> 4, wy >> 4, wz >> 4);
        return shardFor(key).updateBlock(key, wx & 15, wy & 15, wz & 15, opaque, false);
    }

    /**
     * Updates a single block ONLY if its section is already tracked in the grid (avoids
     * creating partial entries for distant un-meshed sections during chunk loading).
     */
    public boolean updateBlockIfPresent(int wx, int wy, int wz, boolean opaque) {
        long key = packSectionKey(wx >> 4, wy >> 4, wz >> 4);
        return shardFor(key).updateBlock(key, wx & 15, wy & 15, wz & 15, opaque, true);
    }

    /**
     * Returns whether the world block {@code (wx, wy, wz)} is a full opaque occluder.
     * Unloaded/unscanned sections conservatively return {@code false}.
     */
    public boolean isOpaque(int wx, int wy, int wz) {
        SectionOcclusionData data = getSection(wx >> 4, wy >> 4, wz >> 4);
        return data != null && data.isOpaque(wx & 15, wy & 15, wz & 15);
    }

    /**
     * Computes the exact 6-bit outgoing {@code GraphDirection} face mask for the camera's
     * origin section. Returns {@code SectionOcclusionData.MASK_ALL} if unloaded or embedded.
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
            return ALL_NEARBY_27;
        }

        int[] incomingMask = new int[27];
        int reachable = 1 << nearbyBitIndex(0, 0, 0);
        incomingMask[nearbyBitIndex(0, 0, 0)] = SectionOcclusionData.MASK_ALL;

        final int[] dirDx = {0, 0, 0, 0, -1, 1};
        final int[] dirDy = {-1, 1, 0, 0, 0, 0};
        final int[] dirDz = {0, 0, -1, 1, 0, 0};

        // Pass 1: 6 face-adjacent neighbors of origin (Manhattan distance 1)
        for (int dir = 0; dir < 6; dir++) {
            if ((originOut & (1 << dir)) != 0) {
                int dx = dirDx[dir];
                int dy = dirDy[dir];
                int dz = dirDz[dir];
                int idx = nearbyBitIndex(dx, dy, dz);
                reachable |= (1 << idx);
                incomingMask[idx] |= (1 << SectionOcclusionData.oppositeDirection(dir));
            }
        }

        // Pass 2: 12 edge-adjacent neighbors (Manhattan distance 2)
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

        // Pass 3: 8 corner-adjacent neighbors (Manhattan distance 3)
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

    private static final class Shard {
        private final StampedLock lock = new StampedLock();
        private final Long2ObjectOpenHashMap<SectionOcclusionData> map = new Long2ObjectOpenHashMap<>(64);

        SectionOcclusionData get(long key) {
            long stamp = this.lock.tryOptimisticRead();
            if (stamp != 0L) {
                try {
                    SectionOcclusionData data = this.map.get(key);
                    if (this.lock.validate(stamp)) {
                        return data;
                    }
                } catch (ArrayIndexOutOfBoundsException ignored) {
                    // Concurrent rehash during optimistic read; fall through to read lock.
                }
            }
            stamp = this.lock.readLock();
            try {
                return this.map.get(key);
            } finally {
                this.lock.unlockRead(stamp);
            }
        }

        void put(long key, SectionOcclusionData data) {
            long stamp = this.lock.writeLock();
            try {
                this.map.put(key, data);
            } finally {
                this.lock.unlockWrite(stamp);
            }
        }

        void remove(long key) {
            long stamp = this.lock.writeLock();
            try {
                this.map.remove(key);
            } finally {
                this.lock.unlockWrite(stamp);
            }
        }

        int purgeOutsideChunkRadius(int centerX, int centerZ, int maxChunkRadius) {
            long stamp = this.lock.writeLock();
            try {
                if (this.map.isEmpty()) {
                    return 0;
                }
                int removed = 0;
                LongIterator it = this.map.keySet().iterator();
                while (it.hasNext()) {
                    long key = it.nextLong();
                    int sx = unpackSectionX(key);
                    int sz = unpackSectionZ(key);
                    if (Math.abs(sx - centerX) > maxChunkRadius || Math.abs(sz - centerZ) > maxChunkRadius) {
                        it.remove();
                        removed++;
                    }
                }
                return removed;
            } finally {
                this.lock.unlockWrite(stamp);
            }
        }

        void clear() {
            long stamp = this.lock.writeLock();
            try {
                this.map.clear();
            } finally {
                this.lock.unlockWrite(stamp);
            }
        }

        int size() {
            long stamp = this.lock.readLock();
            try {
                return this.map.size();
            } finally {
                this.lock.unlockRead(stamp);
            }
        }

        boolean updateBlock(long key, int lx, int ly, int lz, boolean opaque, boolean onlyIfPresent) {
            long stamp = this.lock.writeLock();
            try {
                SectionOcclusionData current = this.map.get(key);
                if (current == null) {
                    if (onlyIfPresent || !opaque) {
                        return false;
                    }
                    current = SectionOcclusionData.ALL_AIR;
                }
                SectionOcclusionData updated = current.withBlockUpdated(lx, ly, lz, opaque);
                if (updated == current) {
                    return false;
                }
                this.map.put(key, updated);
                return true;
            } finally {
                this.lock.unlockWrite(stamp);
            }
        }
    }
}
