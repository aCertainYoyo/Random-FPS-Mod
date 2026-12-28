package io.github.acertainyoyo.randomfps.occlusion;

import java.util.Arrays;

/**
 * Immutable occlusion & air-cavity snapshot for a single 16x16x16 chunk section.
 *
 * <p>Voxel index layout: {@code (ly << 8) | (lz << 4) | lx}, where each horizontal Y-layer
 * occupies exactly 4 contiguous {@code long}s in {@link #opaqueBits}. This lets us detect
 * completely solid horizontal floors/ceilings in 4 instructions via {@link #solidLayerMask}.
 *
 * <p>Non-opaque voxels are partitioned into 6-connected air/transparent cavities (IDs {@code 1..63};
 * {@code 0} means opaque). Each cavity stores a 6-bit boundary face mask matching Sodium's
 * {@code GraphDirection} bit order:
 * <ul>
 *   <li>bit 0 = DOWN  (ly == 0)</li>
 *   <li>bit 1 = UP    (ly == 15)</li>
 *   <li>bit 2 = NORTH (lz == 0)</li>
 *   <li>bit 3 = SOUTH (lz == 15)</li>
 *   <li>bit 4 = WEST  (lx == 0)</li>
 *   <li>bit 5 = EAST  (lx == 15)</li>
 * </ul>
 */
public final class SectionOcclusionData {
    public static final int DIR_DOWN = 0;
    public static final int DIR_UP = 1;
    public static final int DIR_NORTH = 2;
    public static final int DIR_SOUTH = 3;
    public static final int DIR_WEST = 4;
    public static final int DIR_EAST = 5;

    public static final int MASK_DOWN = 1 << DIR_DOWN;
    public static final int MASK_UP = 1 << DIR_UP;
    public static final int MASK_NORTH = 1 << DIR_NORTH;
    public static final int MASK_SOUTH = 1 << DIR_SOUTH;
    public static final int MASK_WEST = 1 << DIR_WEST;
    public static final int MASK_EAST = 1 << DIR_EAST;
    public static final int MASK_ALL = 0x3F;

    public static final int MAX_CAVITIES = 63;

    private static final long[] EMPTY_BITS = new long[64];
    private static final long[] FULL_BITS = new long[64];

    static {
        Arrays.fill(FULL_BITS, -1L);
    }

    /** Shared singleton for a completely non-opaque (empty/air) 16x16x16 section. */
    public static final SectionOcclusionData ALL_AIR = new SectionOcclusionData(
            EMPTY_BITS, 0, (short) 0, 1, null, new byte[]{0, (byte) MASK_ALL}
    );

    /** Shared singleton for a completely opaque (4096 solid blocks) 16x16x16 section. */
    public static final SectionOcclusionData ALL_SOLID = new SectionOcclusionData(
            FULL_BITS, 4096, (short) 0xFFFF, 0, null, new byte[]{0}
    );

    private static final ThreadLocal<short[]> SCRATCH_QUEUE = ThreadLocal.withInitial(() -> new short[4096]);

    private final long[] opaqueBits;
    private final int opaqueCount;
    private final short solidLayerMask;
    private final int cavityCount;
    private final byte[] cavityIds;
    private final byte[] cavityFaceMask;

    private SectionOcclusionData(
            long[] opaqueBits,
            int opaqueCount,
            short solidLayerMask,
            int cavityCount,
            byte[] cavityIds,
            byte[] cavityFaceMask
    ) {
        this.opaqueBits = opaqueBits;
        this.opaqueCount = opaqueCount;
        this.solidLayerMask = solidLayerMask;
        this.cavityCount = cavityCount;
        this.cavityIds = cavityIds;
        this.cavityFaceMask = cavityFaceMask;
    }

    public static int voxelIndex(int lx, int ly, int lz) {
        return (ly << 8) | (lz << 4) | lx;
    }

    public static int oppositeDirection(int dir) {
        return dir ^ 1;
    }

    /**
     * Builds an immutable {@link SectionOcclusionData} from a 64-long opaque bitset.
     * Ownership of {@code bits} is copied if needed so callers may reuse scratch arrays.
     */
    public static SectionOcclusionData fromOpaqueBits(long[] bits, int opaqueCount) {
        if (opaqueCount <= 0) {
            return ALL_AIR;
        }
        if (opaqueCount >= 4096) {
            return ALL_SOLID;
        }

        long[] copy = Arrays.copyOf(bits, 64);
        return buildMixed(copy, opaqueCount);
    }

    private static SectionOcclusionData buildMixed(long[] bits, int opaqueCount) {
        int solidMask = 0;
        for (int ly = 0; ly < 16; ly++) {
            int base = ly << 2;
            if ((bits[base] & bits[base + 1] & bits[base + 2] & bits[base + 3]) == -1L) {
                solidMask |= (1 << ly);
            }
        }

        byte[] cavityIds = new byte[4096];
        byte[] faceMasks = new byte[MAX_CAVITIES + 1];
        short[] queue = SCRATCH_QUEUE.get();
        int nextCavity = 0;

        for (int idx = 0; idx < 4096; idx++) {
            if (cavityIds[idx] != 0) {
                continue;
            }
            if (((bits[idx >>> 6] >>> (idx & 63)) & 1L) != 0L) {
                continue;
            }

            if (nextCavity < MAX_CAVITIES) {
                nextCavity++;
            }
            byte cid = (byte) nextCavity;
            int faces = faceMasks[nextCavity] & 0xFF;

            int head = 0;
            int tail = 0;
            cavityIds[idx] = cid;
            queue[tail++] = (short) idx;

            while (head < tail) {
                int cur = queue[head++] & 0xFFF;
                int lx = cur & 15;
                int lz = (cur >>> 4) & 15;
                int ly = cur >>> 8;

                // -X (WEST)
                if (lx == 0) {
                    faces |= MASK_WEST;
                } else {
                    int n = cur - 1;
                    if (cavityIds[n] == 0 && ((bits[n >>> 6] >>> (n & 63)) & 1L) == 0L) {
                        cavityIds[n] = cid;
                        queue[tail++] = (short) n;
                    }
                }

                // +X (EAST)
                if (lx == 15) {
                    faces |= MASK_EAST;
                } else {
                    int n = cur + 1;
                    if (cavityIds[n] == 0 && ((bits[n >>> 6] >>> (n & 63)) & 1L) == 0L) {
                        cavityIds[n] = cid;
                        queue[tail++] = (short) n;
                    }
                }

                // -Z (NORTH)
                if (lz == 0) {
                    faces |= MASK_NORTH;
                } else {
                    int n = cur - 16;
                    if (cavityIds[n] == 0 && ((bits[n >>> 6] >>> (n & 63)) & 1L) == 0L) {
                        cavityIds[n] = cid;
                        queue[tail++] = (short) n;
                    }
                }

                // +Z (SOUTH)
                if (lz == 15) {
                    faces |= MASK_SOUTH;
                } else {
                    int n = cur + 16;
                    if (cavityIds[n] == 0 && ((bits[n >>> 6] >>> (n & 63)) & 1L) == 0L) {
                        cavityIds[n] = cid;
                        queue[tail++] = (short) n;
                    }
                }

                // -Y (DOWN)
                if (ly == 0) {
                    faces |= MASK_DOWN;
                } else {
                    int n = cur - 256;
                    if (cavityIds[n] == 0 && ((bits[n >>> 6] >>> (n & 63)) & 1L) == 0L) {
                        cavityIds[n] = cid;
                        queue[tail++] = (short) n;
                    }
                }

                // +Y (UP)
                if (ly == 15) {
                    faces |= MASK_UP;
                } else {
                    int n = cur + 256;
                    if (cavityIds[n] == 0 && ((bits[n >>> 6] >>> (n & 63)) & 1L) == 0L) {
                        cavityIds[n] = cid;
                        queue[tail++] = (short) n;
                    }
                }
            }

            faceMasks[nextCavity] = (byte) faces;
        }

        byte[] trimmedMasks = Arrays.copyOf(faceMasks, nextCavity + 1);
        return new SectionOcclusionData(bits, opaqueCount, (short) solidMask, nextCavity, cavityIds, trimmedMasks);
    }

    /**
     * Returns a new {@link SectionOcclusionData} with one block's opacity updated, or {@code this}
     * if the block already had that opacity.
     */
    public SectionOcclusionData withBlockUpdated(int lx, int ly, int lz, boolean opaque) {
        int idx = voxelIndex(lx, ly, lz);
        int word = idx >>> 6;
        long mask = 1L << (idx & 63);
        boolean wasOpaque = (this.opaqueBits[word] & mask) != 0L;
        if (wasOpaque == opaque) {
            return this;
        }

        int newCount = this.opaqueCount + (opaque ? 1 : -1);
        if (newCount <= 0) {
            return ALL_AIR;
        }
        if (newCount >= 4096) {
            return ALL_SOLID;
        }

        long[] copy = Arrays.copyOf(this.opaqueBits, 64);
        if (opaque) {
            copy[word] |= mask;
        } else {
            copy[word] &= ~mask;
        }
        return buildMixed(copy, newCount);
    }

    public boolean isAllAir() {
        return this.opaqueCount == 0;
    }

    public boolean isAllSolid() {
        return this.opaqueCount == 4096;
    }

    public int getOpaqueCount() {
        return this.opaqueCount;
    }

    public boolean isOpaque(int lx, int ly, int lz) {
        if (this.opaqueCount == 0) {
            return false;
        }
        if (this.opaqueCount == 4096) {
            return true;
        }
        int idx = voxelIndex(lx, ly, lz);
        return ((this.opaqueBits[idx >>> 6] >>> (idx & 63)) & 1L) != 0L;
    }

    public boolean isLayerSolid(int ly) {
        return ((this.solidLayerMask >>> ly) & 1) != 0;
    }

    public short getSolidLayerMask() {
        return this.solidLayerMask;
    }

    public int getCavityCount() {
        return this.cavityCount;
    }

    public boolean hasMultipleCavities() {
        return this.cavityCount > 1;
    }

    /**
     * Returns the cavity ID at {@code (lx, ly, lz)}: {@code 0} if opaque, {@code 1..63} otherwise.
     */
    public int getCavityId(int lx, int ly, int lz) {
        if (this.opaqueCount == 0) {
            return 1;
        }
        if (this.opaqueCount == 4096) {
            return 0;
        }
        return this.cavityIds[voxelIndex(lx, ly, lz)] & 0xFF;
    }

    /**
     * Returns the 6-bit boundary face mask ({@link #MASK_DOWN}..{@link #MASK_EAST})
     * reachable from {@code cavityId}.
     */
    public int getCavityFaceMask(int cavityId) {
        if (cavityId <= 0 || cavityId >= this.cavityFaceMask.length) {
            return 0;
        }
        return this.cavityFaceMask[cavityId] & 0xFF;
    }

    public boolean isCavitySealedInternal(int cavityId) {
        return cavityId > 0 && getCavityFaceMask(cavityId) == 0;
    }

    /**
     * Returns a 64-bit mask where bit {@code c} is 1 iff cavity {@code c} touches at least
     * one of the faces in {@code incomingDirectionMask}.
     */
    public long computeReachableCavityMask(int incomingDirectionMask) {
        if (this.cavityCount == 0 || incomingDirectionMask == 0) {
            return 0L;
        }
        if (this.opaqueCount == 0) {
            return 1L << 1;
        }
        long result = 0L;
        for (int c = 1; c <= this.cavityCount; c++) {
            if ((this.cavityFaceMask[c] & incomingDirectionMask) != 0) {
                result |= (1L << c);
            }
        }
        return result;
    }

    /**
     * Computes the 6-bit outgoing face mask reachable from a camera located at section-local
     * coordinates {@code (localX, localY, localZ)} with a small near-clip probe box.
     *
     * <p>Returns {@code -1} if every probed voxel is opaque (e.g., camera is inside a solid block),
     * signaling callers to fall back conservatively to open visibility.
     */
    public int computeCameraOutgoingMask(double localX, double localY, double localZ, double probeMargin) {
        if (this.opaqueCount == 0) {
            return MASK_ALL;
        }
        if (this.opaqueCount == 4096) {
            return -1;
        }

        int minX = clampLocal((int) Math.floor(localX - probeMargin));
        int maxX = clampLocal((int) Math.floor(localX + probeMargin));
        int minY = clampLocal((int) Math.floor(localY - probeMargin));
        int maxY = clampLocal((int) Math.floor(localY + probeMargin));
        int minZ = clampLocal((int) Math.floor(localZ - probeMargin));
        int maxZ = clampLocal((int) Math.floor(localZ + probeMargin));

        int centerX = clampLocal((int) Math.floor(localX));
        int centerY = clampLocal((int) Math.floor(localY));
        int centerZ = clampLocal((int) Math.floor(localZ));

        int centerCavity = getCavityId(centerX, centerY, centerZ);
        if (centerCavity != 0) {
            // Fast path: also include any face-adjacent open voxels within the probe margin
            // so near-plane grazing along a transparent slit never seals it off.
            int mask = getCavityFaceMask(centerCavity);
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        int c = getCavityId(x, y, z);
                        if (c != 0) {
                            mask |= getCavityFaceMask(c);
                        }
                    }
                }
            }
            return mask;
        }

        // Camera eye center is inside a solid block; probe around the near-clip box.
        int mask = 0;
        boolean foundAnyOpen = false;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    int c = getCavityId(x, y, z);
                    if (c != 0) {
                        foundAnyOpen = true;
                        mask |= getCavityFaceMask(c);
                    }
                }
            }
        }
        return foundAnyOpen ? mask : -1;
    }

    /**
     * Computes the 64-bit mask of cavities touched by the camera probe box in this section.
     * Returns {@code ~0L} if all probed voxels are opaque (conservative fallback).
     */
    public long computeCameraCavityMask(double localX, double localY, double localZ, double probeMargin) {
        if (this.opaqueCount == 0) {
            return 1L << 1;
        }
        if (this.opaqueCount == 4096) {
            return ~0L;
        }

        int minX = clampLocal((int) Math.floor(localX - probeMargin));
        int maxX = clampLocal((int) Math.floor(localX + probeMargin));
        int minY = clampLocal((int) Math.floor(localY - probeMargin));
        int maxY = clampLocal((int) Math.floor(localY + probeMargin));
        int minZ = clampLocal((int) Math.floor(localZ - probeMargin));
        int maxZ = clampLocal((int) Math.floor(localZ + probeMargin));

        long mask = 0L;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    int c = getCavityId(x, y, z);
                    if (c != 0) {
                        mask |= (1L << c);
                    }
                }
            }
        }
        return mask != 0L ? mask : ~0L;
    }

    /**
     * Returns the union of boundary faces reachable from any cavity that touches {@code entryFace}.
     * Used to determine whether visibility can enter a neighbor section on {@code entryFace}
     * and exit out of another face into an edge/corner neighbor.
     */
    public int getOutgoingFacesFromEntryFace(int entryFaceMask) {
        if (this.opaqueCount == 0) {
            return MASK_ALL;
        }
        if (this.opaqueCount == 4096 || entryFaceMask == 0) {
            return 0;
        }
        int out = 0;
        for (int c = 1; c <= this.cavityCount; c++) {
            int fm = this.cavityFaceMask[c] & 0xFF;
            if ((fm & entryFaceMask) != 0) {
                out |= fm;
            }
        }
        return out;
    }

    /**
     * Checks whether the 16x16 face of this section on {@code dir} has at least one non-opaque block.
     */
    public boolean hasOpenVoxelOnFace(int dir) {
        if (this.opaqueCount == 0) {
            return true;
        }
        if (this.opaqueCount == 4096) {
            return false;
        }
        int bit = 1 << dir;
        for (int c = 1; c <= this.cavityCount; c++) {
            if ((this.cavityFaceMask[c] & bit) != 0) {
                return true;
            }
        }
        return false;
    }

    private static int clampLocal(int v) {
        return v < 0 ? 0 : (v > 15 ? 15 : v);
    }
}
