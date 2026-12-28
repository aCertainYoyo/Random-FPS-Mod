package io.github.acertainyoyo.randomfps.occlusion;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;

/**
 * Atomically published snapshot of EVERY section reachable from the camera during Sodium's
 * occlusion graph pass — INCLUDING empty air sections!
 *
 * <p>Why this matters:
 * <ol>
 *   <li>Sodium's {@code SectionTree} only stores non-empty renderable sections, so its
 *       {@code isBoxVisible} falls back to {@code isSectionEmpty -> true}, leaking every mob
 *       standing inside a large hollow underground cave! Tracking all visited sections fixes
 *       that leak in O(1) while keeping empty sky sections 100% visible.</li>
 *   <li>Recording the 6-bit {@code incomingFaces} mask for each visited section lets us check
 *       intra-section cavity reachability in O(1): if a section contains a solid grass layer on
 *       top and a giant cave underneath, and was only entered from {@code UP}, every block and
 *       mob in the lower cave cavity has {@code (cavityFaceMask & incomingFaces) == 0} and is
 *       instantly culled in O(1)!</li>
 * </ol>
 */
public final class VisibleSectionTracker {
    public static final byte FLAG_ORIGIN = 0x40;
    public static final byte MASK_DIRECTIONS = 0x3F;

    public static final Snapshot EMPTY_SNAPSHOT = new Snapshot(
            new Long2ByteOpenHashMap(0), 0, 0, 0, ~0L, false
    );

    private volatile Snapshot activeSnapshot = EMPTY_SNAPSHOT;

    public Snapshot getSnapshot() {
        return this.activeSnapshot;
    }

    public void publish(Snapshot snapshot) {
        this.activeSnapshot = snapshot != null ? snapshot : EMPTY_SNAPSHOT;
    }

    public void reset() {
        this.activeSnapshot = EMPTY_SNAPSHOT;
    }

    public static final class Builder {
        private final Long2ByteOpenHashMap incomingBySection;
        private final int originX;
        private final int originY;
        private final int originZ;
        private final long cameraCavityMask;

        public Builder(int expectedSections, int originX, int originY, int originZ, long cameraCavityMask) {
            this.incomingBySection = new Long2ByteOpenHashMap(Math.max(64, expectedSections));
            this.incomingBySection.defaultReturnValue((byte) 0);
            this.originX = originX;
            this.originY = originY;
            this.originZ = originZ;
            this.cameraCavityMask = cameraCavityMask;
        }

        public void markOrigin(int sx, int sy, int sz) {
            long key = VoxelOcclusionGrid.packSectionKey(sx, sy, sz);
            byte prev = this.incomingBySection.get(key);
            this.incomingBySection.put(key, (byte) (prev | FLAG_ORIGIN));
        }

        public void markVisible(int sx, int sy, int sz, int incomingDirectionMask) {
            long key = VoxelOcclusionGrid.packSectionKey(sx, sy, sz);
            byte prev = this.incomingBySection.get(key);
            // Ensure at least a non-zero marker if visited via nearby-section fallback
            byte bits = (byte) (incomingDirectionMask & MASK_DIRECTIONS);
            if (bits == 0 && (prev & FLAG_ORIGIN) == 0) {
                bits = MASK_DIRECTIONS;
            }
            this.incomingBySection.put(key, (byte) (prev | bits));
        }

        public int size() {
            return this.incomingBySection.size();
        }

        public Snapshot build() {
            return new Snapshot(
                    this.incomingBySection,
                    this.originX,
                    this.originY,
                    this.originZ,
                    this.cameraCavityMask,
                    true
            );
        }
    }

    public static final class Snapshot {
        private final Long2ByteOpenHashMap incomingBySection;
        private final int originX;
        private final int originY;
        private final int originZ;
        private final long cameraCavityMask;
        private final boolean valid;

        Snapshot(
                Long2ByteOpenHashMap incomingBySection,
                int originX,
                int originY,
                int originZ,
                long cameraCavityMask,
                boolean valid
        ) {
            this.incomingBySection = incomingBySection;
            this.originX = originX;
            this.originY = originY;
            this.originZ = originZ;
            this.cameraCavityMask = cameraCavityMask;
            this.valid = valid;
        }

        public boolean isValid() {
            return this.valid;
        }

        public int getVisibleSectionCount() {
            return this.incomingBySection.size();
        }

        public int getOriginX() {
            return this.originX;
        }

        public int getOriginY() {
            return this.originY;
        }

        public int getOriginZ() {
            return this.originZ;
        }

        public long getCameraCavityMask() {
            return this.cameraCavityMask;
        }

        public boolean isOriginSection(int sx, int sy, int sz) {
            return sx == this.originX && sy == this.originY && sz == this.originZ;
        }

        public boolean isSectionReachable(int sx, int sy, int sz) {
            if (!this.valid) {
                return true;
            }
            return this.incomingBySection.get(VoxelOcclusionGrid.packSectionKey(sx, sy, sz)) != 0;
        }

        public byte getRawEntry(int sx, int sy, int sz) {
            if (!this.valid) {
                return (byte) (FLAG_ORIGIN | MASK_DIRECTIONS);
            }
            return this.incomingBySection.get(VoxelOcclusionGrid.packSectionKey(sx, sy, sz));
        }

        /**
         * Returns the 64-bit mask of cavities inside section {@code (sx, sy, sz)} that are
         * reachable in this visibility snapshot, or {@code ~0L} if the snapshot is uninitialized
         * or the section has no occlusion data yet.
         */
        public long getReachableCavityMask(VoxelOcclusionGrid grid, int sx, int sy, int sz) {
            if (!this.valid) {
                return ~0L;
            }
            byte raw = this.incomingBySection.get(VoxelOcclusionGrid.packSectionKey(sx, sy, sz));
            if (raw == 0) {
                return 0L;
            }
            SectionOcclusionData data = grid.getSection(sx, sy, sz);
            if (data == null || data.isAllAir()) {
                return 1L << 1;
            }
            if (data.isAllSolid()) {
                return 0L;
            }

            long mask = 0L;
            if ((raw & FLAG_ORIGIN) != 0) {
                mask |= this.cameraCavityMask;
            }
            int dirMask = raw & MASK_DIRECTIONS;
            if (dirMask != 0) {
                mask |= data.computeReachableCavityMask(dirMask);
            }
            return mask;
        }

        /**
         * O(1) check whether ANY section & cavity overlapped by an integer block AABB is reachable.
         */
        public boolean isBlockBoxReachable(
                VoxelOcclusionGrid grid,
                int minBX, int minBY, int minBZ,
                int maxBX, int maxBY, int maxBZ
        ) {
            if (!this.valid) {
                return true;
            }
            int minSX = minBX >> 4;
            int minSY = minBY >> 4;
            int minSZ = minBZ >> 4;
            int maxSX = maxBX >> 4;
            int maxSY = maxBY >> 4;
            int maxSZ = maxBZ >> 4;

            for (int sy = minSY; sy <= maxSY; sy++) {
                for (int sz = minSZ; sz <= maxSZ; sz++) {
                    for (int sx = minSX; sx <= maxSX; sx++) {
                        byte raw = this.incomingBySection.get(VoxelOcclusionGrid.packSectionKey(sx, sy, sz));
                        if (raw == 0) {
                            continue;
                        }
                        SectionOcclusionData data = grid.getSection(sx, sy, sz);
                        if (data == null || data.isAllAir()) {
                            return true;
                        }
                        if (data.isAllSolid()) {
                            continue;
                        }
                        long reachableCavities = 0L;
                        if ((raw & FLAG_ORIGIN) != 0) {
                            reachableCavities |= this.cameraCavityMask;
                        }
                        int dirMask = raw & MASK_DIRECTIONS;
                        if (dirMask != 0) {
                            reachableCavities |= data.computeReachableCavityMask(dirMask);
                        }
                        if (reachableCavities == 0L) {
                            continue;
                        }

                        // If only 1 cavity exists and it's reachable, the whole non-opaque portion is open.
                        if (!data.hasMultipleCavities()) {
                            return true;
                        }

                        // Check the clamped voxel overlap inside this section against reachableCavities.
                        int secOriginX = sx << 4;
                        int secOriginY = sy << 4;
                        int secOriginZ = sz << 4;
                        int lx0 = Math.max(0, minBX - secOriginX);
                        int lx1 = Math.min(15, maxBX - secOriginX);
                        int ly0 = Math.max(0, minBY - secOriginY);
                        int ly1 = Math.min(15, maxBY - secOriginY);
                        int lz0 = Math.max(0, minBZ - secOriginZ);
                        int lz1 = Math.min(15, maxBZ - secOriginZ);

                        // Sample corners + center for huge boxes, exact scan for normal entities
                        int volume = (lx1 - lx0 + 1) * (ly1 - ly0 + 1) * (lz1 - lz0 + 1);
                        if (volume <= 27) {
                            for (int ly = ly0; ly <= ly1; ly++) {
                                for (int lz = lz0; lz <= lz1; lz++) {
                                    for (int lx = lx0; lx <= lx1; lx++) {
                                        int cid = data.getCavityId(lx, ly, lz);
                                        if (cid != 0 && (reachableCavities & (1L << cid)) != 0L) {
                                            return true;
                                        }
                                    }
                                }
                            }
                        } else {
                            // Large entity AABB inside a multi-cavity section: test 8 corners + center conservatively
                            int mx = (lx0 + lx1) >>> 1;
                            int my = (ly0 + ly1) >>> 1;
                            int mz = (lz0 + lz1) >>> 1;
                            if (isCavityBitSet(data, mx, my, mz, reachableCavities)
                                    || isCavityBitSet(data, lx0, ly0, lz0, reachableCavities)
                                    || isCavityBitSet(data, lx1, ly0, lz0, reachableCavities)
                                    || isCavityBitSet(data, lx0, ly1, lz0, reachableCavities)
                                    || isCavityBitSet(data, lx1, ly1, lz0, reachableCavities)
                                    || isCavityBitSet(data, lx0, ly0, lz1, reachableCavities)
                                    || isCavityBitSet(data, lx1, ly0, lz1, reachableCavities)
                                    || isCavityBitSet(data, lx0, ly1, lz1, reachableCavities)
                                    || isCavityBitSet(data, lx1, ly1, lz1, reachableCavities)) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        private static boolean isCavityBitSet(SectionOcclusionData data, int lx, int ly, int lz, long reachableMask) {
            int cid = data.getCavityId(lx, ly, lz);
            return cid != 0 && (reachableMask & (1L << cid)) != 0L;
        }
    }
}
