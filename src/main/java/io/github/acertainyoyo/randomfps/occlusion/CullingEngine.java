package io.github.acertainyoyo.randomfps.occlusion;

import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.stats.CullingStats;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * High-performance visibility & occlusion culling coordinator combining:
 * <ol>
 *   <li><b>Tier 1 (O(1) Section &amp; Cavity Gate)</b>: rejects entities, block entities, and
 *       particles located in unreachable chunk sections or sealed intra-section cavities
 *       without casting a single ray.</li>
 *   <li><b>Tier 2 (Per-Frame Spatial Box Cache)</b>: deduplicates visibility tests for dense
 *       crowds (e.g., thousands of mobs in the same hidden room/cave) within the same frame.</li>
 *   <li><b>Tier 3 (Zero-Allocation 3D DDA Voxel Raycaster)</b>: traces conservative AABB
 *       sample rays directly over {@link VoxelOcclusionGrid}'s 64-long opaque bitsets,
 *       testing each visible entity's cached {@code lastVisiblePointIdx} first so visible
 *       entities exit on ray #1.</li>
 * </ol>
 */
public final class CullingEngine {
    public static final double CAMERA_PROBE_MARGIN = 0.18;
    public static final double ENTITY_AABB_MARGIN = 0.15;
    public static final double BLOCK_ENTITY_MARGIN = 0.08;
    public static final double MAX_ENTITY_VOLUME_FOR_RAYCAST = 4096.0;

    private static final byte CACHE_UNKNOWN = 0;
    private static final byte CACHE_HIDDEN = 1;
    private static final byte CACHE_VISIBLE = 2;

    private final VoxelOcclusionGrid grid = new VoxelOcclusionGrid();
    private final VisibleSectionTracker visibleSections = new VisibleSectionTracker();
    private final CullingStats stats = new CullingStats();

    // Per-frame spatial caches (main render thread only; cleared each frame in beginFrame)
    private final Long2ByteOpenHashMap frameEntityBoxCache = new Long2ByteOpenHashMap(2048);
    private final Long2ByteOpenHashMap frameParticleVoxelCache = new Long2ByteOpenHashMap(1024);
    private final Int2ByteOpenHashMap entityVisibleSampleHint = new Int2ByteOpenHashMap(2048);

    // Tracks sections built with at least one skipped boundary-touching cavity (guarded by monitor)
    private final LongOpenHashSet partialCavitySections = new LongOpenHashSet(256);

    private double camX;
    private double camY;
    private double camZ;
    private int camSectionX;
    private int camSectionY;
    private int camSectionZ;
    private boolean spectatorRelaxed;
    private boolean cameraInitialized;

    private int lastCamOriginOutgoingMask = -1;
    private long lastCamOriginCavityMask = -1L;
    private int lastCamBlockX = Integer.MIN_VALUE;
    private int lastCamBlockY = Integer.MIN_VALUE;
    private int lastCamBlockZ = Integer.MIN_VALUE;
    private boolean cameraSectionChangedThisFrame;

    private int frameCounter;

    public CullingEngine() {
        this.frameEntityBoxCache.defaultReturnValue(CACHE_UNKNOWN);
        this.frameParticleVoxelCache.defaultReturnValue(CACHE_UNKNOWN);
        this.entityVisibleSampleHint.defaultReturnValue((byte) -1);
    }

    public VoxelOcclusionGrid getGrid() {
        return this.grid;
    }

    public VisibleSectionTracker getVisibleSections() {
        return this.visibleSections;
    }

    public CullingStats getStats() {
        return this.stats;
    }

    public boolean isSpectatorRelaxed() {
        return this.spectatorRelaxed;
    }

    public double getCamX() {
        return this.camX;
    }

    public double getCamY() {
        return this.camY;
    }

    public double getCamZ() {
        return this.camZ;
    }

    public int getCamSectionX() {
        return this.camSectionX;
    }

    public int getCamSectionY() {
        return this.camSectionY;
    }

    public int getCamSectionZ() {
        return this.camSectionZ;
    }

    public void resetWorld() {
        this.grid.clear();
        this.visibleSections.reset();
        this.frameEntityBoxCache.clear();
        this.frameParticleVoxelCache.clear();
        this.entityVisibleSampleHint.clear();
        synchronized (this.partialCavitySections) {
            this.partialCavitySections.clear();
        }
        this.cameraInitialized = false;
        this.lastCamOriginOutgoingMask = -1;
        this.lastCamOriginCavityMask = -1L;
        this.lastCamBlockX = Integer.MIN_VALUE;
        this.lastCamBlockY = Integer.MIN_VALUE;
        this.lastCamBlockZ = Integer.MIN_VALUE;
        this.cameraSectionChangedThisFrame = false;
    }

    public boolean isCameraInitialized() {
        return this.cameraInitialized;
    }

    public boolean consumeCameraSectionChanged() {
        boolean changed = this.cameraSectionChangedThisFrame;
        this.cameraSectionChangedThisFrame = false;
        return changed;
    }

    /**
     * Advances the per-frame state from the render thread before terrain and entity extraction.
     *
     * @return {@code true} if the camera's exact air-cavity state changed and Sodium's occlusion
     *         graph should be marked dirty immediately.
     */
    public boolean beginFrame(double camX, double camY, double camZ, boolean isSpectator, RandomFpsConfig config) {
        this.stats.finishFrameAndReset(this.visibleSections.getSnapshot().getVisibleSectionCount());

        this.camX = camX;
        this.camY = camY;
        this.camZ = camZ;

        int bx = (int) Math.floor(camX);
        int by = (int) Math.floor(camY);
        int bz = (int) Math.floor(camZ);
        int sx = bx >> 4;
        int sy = by >> 4;
        int sz = bz >> 4;

        boolean sectionChanged = !this.cameraInitialized
                || sx != this.camSectionX
                || sy != this.camSectionY
                || sz != this.camSectionZ;

        this.camSectionX = sx;
        this.camSectionY = sy;
        this.camSectionZ = sz;
        if (sectionChanged) {
            this.cameraSectionChangedThisFrame = true;
        }

        boolean newSpectatorRelaxed = isSpectator && config.disableInSpectator;
        boolean spectatorChanged = this.cameraInitialized && (newSpectatorRelaxed != this.spectatorRelaxed);
        this.spectatorRelaxed = newSpectatorRelaxed;
        this.cameraInitialized = true;

        this.frameEntityBoxCache.clear();
        this.frameParticleVoxelCache.clear();
        if ((++this.frameCounter & 0x3FF) == 0 && this.entityVisibleSampleHint.size() > 8192) {
            this.entityVisibleSampleHint.clear();
        }

        if (!config.enabled || newSpectatorRelaxed || !config.strictCaveCulling) {
            return spectatorChanged;
        }

        boolean blockChanged = bx != this.lastCamBlockX || by != this.lastCamBlockY || bz != this.lastCamBlockZ;
        if (sectionChanged || blockChanged || spectatorChanged) {
            this.lastCamBlockX = bx;
            this.lastCamBlockY = by;
            this.lastCamBlockZ = bz;

            int outgoingMask = this.grid.computeCameraOriginOutgoingMask(camX, camY, camZ, CAMERA_PROBE_MARGIN);
            long cavityMask = this.grid.computeCameraOriginCavityMask(camX, camY, camZ, CAMERA_PROBE_MARGIN);
            boolean cavityChanged = outgoingMask != this.lastCamOriginOutgoingMask
                    || cavityMask != this.lastCamOriginCavityMask;
            this.lastCamOriginOutgoingMask = outgoingMask;
            this.lastCamOriginCavityMask = cavityMask;
            return cavityChanged || spectatorChanged;
        }

        return false;
    }

    /**
     * Checks whether an axis-aligned box overlaps any section reachable in the latest
     * occlusion pass (fixes Sodium's {@code isSectionEmpty -> true} leak in hollow caves).
     */
    public boolean isBoxInReachableSection(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        if (this.spectatorRelaxed) {
            return true;
        }
        VisibleSectionTracker.Snapshot snap = this.visibleSections.getSnapshot();
        if (!snap.isValid()) {
            return true;
        }
        int minBX = (int) Math.floor(minX);
        int minBY = (int) Math.floor(minY);
        int minBZ = (int) Math.floor(minZ);
        int maxBX = (int) Math.floor(maxX);
        int maxBY = (int) Math.floor(maxY);
        int maxBZ = (int) Math.floor(maxZ);
        return snap.isBlockBoxReachable(this.grid, minBX, minBY, minBZ, maxBX, maxBY, maxBZ);
    }

    /**
     * Full 3-tier visibility test for an entity:
     * <ol>
     *   <li>O(1) section &amp; intra-section cavity reachability</li>
     *   <li>Per-frame quantized block-box cache</li>
     *   <li>Zero-allocation 3D DDA multi-point AABB voxel raycast</li>
     * </ol>
     */
    public boolean isEntityVisible(
            int entityId,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            RandomFpsConfig config
    ) {
        if (!config.enabled || this.spectatorRelaxed || !this.cameraInitialized) {
            return true;
        }

        this.stats.recordEntityTested();

        // Extremely close to camera: always visible without raycast overhead
        double padMinX = minX - ENTITY_AABB_MARGIN;
        double padMinY = minY - ENTITY_AABB_MARGIN;
        double padMinZ = minZ - ENTITY_AABB_MARGIN;
        double padMaxX = maxX + ENTITY_AABB_MARGIN;
        double padMaxY = maxY + ENTITY_AABB_MARGIN;
        double padMaxZ = maxZ + ENTITY_AABB_MARGIN;

        if (this.camX >= padMinX && this.camX <= padMaxX
                && this.camY >= padMinY && this.camY <= padMaxY
                && this.camZ >= padMinZ && this.camZ <= padMaxZ) {
            return true;
        }

        // Giant boss/display entities bypass aggressive voxel culling
        double volume = (maxX - minX) * (maxY - minY) * (maxZ - minZ);
        if (volume > MAX_ENTITY_VOLUME_FOR_RAYCAST) {
            return true;
        }

        int minBX = (int) Math.floor(padMinX);
        int minBY = (int) Math.floor(padMinY);
        int minBZ = (int) Math.floor(padMinZ);
        int maxBX = (int) Math.floor(padMaxX);
        int maxBY = (int) Math.floor(padMaxY);
        int maxBZ = (int) Math.floor(padMaxZ);

        // Tier 1: O(1) reachable section + intra-section cavity gate
        if (config.strictEmptySectionEntityCulling || config.strictCaveCulling) {
            VisibleSectionTracker.Snapshot snap = this.visibleSections.getSnapshot();
            if (snap.isValid() && !snap.isBlockBoxReachable(this.grid, minBX, minBY, minBZ, maxBX, maxBY, maxBZ)) {
                this.stats.recordEntityCulledBySection();
                return false;
            }
        }

        if (!config.entityVoxelCulling) {
            return true;
        }

        // Tier 2: Per-frame spatial block-box cache (deduplicates packed mob swarms)
        int spanX = maxBX - minBX;
        int spanY = maxBY - minBY;
        int spanZ = maxBZ - minBZ;
        boolean cacheable = spanX <= 3 && spanY <= 3 && spanZ <= 3;
        long boxKey = 0L;
        if (cacheable) {
            boxKey = packSmallBoxKey(minBX, minBY, minBZ, spanX, spanY, spanZ);
            byte cached = this.frameEntityBoxCache.get(boxKey);
            if (cached == CACHE_HIDDEN) {
                this.stats.recordEntityCulledByCache();
                return false;
            }
            if (cached == CACHE_VISIBLE) {
                return true;
            }
        }

        // Tier 3: Zero-allocation 3D DDA raycast over opaque bitsets
        int hint = this.entityVisibleSampleHint.get(entityId);
        int hitSample = VoxelRaycaster.findVisibleBoxSample(
                this.grid,
                this.camX, this.camY, this.camZ,
                minX, minY, minZ,
                maxX, maxY, maxZ,
                ENTITY_AABB_MARGIN,
                config.maxRaycastDistance,
                hint
        );

        if (hitSample >= 0) {
            this.entityVisibleSampleHint.put(entityId, (byte) hitSample);
            if (cacheable) {
                this.frameEntityBoxCache.put(boxKey, CACHE_VISIBLE);
            }
            return true;
        }

        if (cacheable) {
            this.frameEntityBoxCache.put(boxKey, CACHE_HIDDEN);
        }
        this.stats.recordEntityCulledByRaycast();
        return false;
    }

    /**
     * Visibility test for a non-global block entity (chest, sign, spawner, banner, etc.) at {@code (bx, by, bz)}.
     */
    public boolean isBlockEntityVisible(int bx, int by, int bz, RandomFpsConfig config) {
        if (!config.enabled || !config.blockEntityVoxelCulling || this.spectatorRelaxed || !this.cameraInitialized) {
            return true;
        }

        this.stats.recordBlockEntityTested();

        // Tier 1: O(1) reachable section + intra-section cavity check
        VisibleSectionTracker.Snapshot snap = this.visibleSections.getSnapshot();
        if (snap.isValid() && !snap.isBlockBoxReachable(this.grid, bx, by, bz, bx, by, bz)) {
            this.stats.recordBlockEntityCulled();
            return false;
        }

        // Tier 2/3: 3D DDA voxel raycast to the block's 1x1x1 volume
        int sample = VoxelRaycaster.findVisibleBoxSample(
                this.grid,
                this.camX, this.camY, this.camZ,
                bx, by, bz,
                bx + 1.0, by + 1.0, bz + 1.0,
                BLOCK_ENTITY_MARGIN,
                config.maxRaycastDistance,
                -1
        );
        if (sample < 0) {
            this.stats.recordBlockEntityCulled();
            return false;
        }
        return true;
    }

    /**
     * Ultra-fast visibility test for a single particle at {@code (px, py, pz)}.
     */
    public boolean isParticleVisible(double px, double py, double pz, RandomFpsConfig config) {
        if (!config.enabled || !config.particleVoxelCulling || this.spectatorRelaxed || !this.cameraInitialized) {
            return true;
        }

        this.stats.recordParticleTested();

        int bx = (int) Math.floor(px);
        int by = (int) Math.floor(py);
        int bz = (int) Math.floor(pz);

        // Very close to camera: skip work
        double dx = px - this.camX;
        double dy = py - this.camY;
        double dz = pz - this.camZ;
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq < 2.25) {
            return true;
        }

        long maxDist = config.maxRaycastDistance;
        if (distSq > maxDist * maxDist) {
            return true;
        }

        // Tier 1: O(1) reachable section + cavity check
        VisibleSectionTracker.Snapshot snap = this.visibleSections.getSnapshot();
        if (snap.isValid() && !snap.isBlockBoxReachable(this.grid, bx, by, bz, bx, by, bz)) {
            this.stats.recordParticleCulled();
            return false;
        }

        // Tier 2: Per-frame voxel cache
        long voxelKey = packBlockPos(bx, by, bz);
        byte cached = this.frameParticleVoxelCache.get(voxelKey);
        if (cached == CACHE_HIDDEN) {
            this.stats.recordParticleCulled();
            return false;
        }
        if (cached == CACHE_VISIBLE) {
            return true;
        }

        // Tier 3: Single fast DDA ray to voxel center
        boolean visible = VoxelRaycaster.hasLineOfSight(
                this.grid,
                this.camX, this.camY, this.camZ,
                bx + 0.5, by + 0.5, bz + 0.5,
                config.maxRaycastDistance * 3 + 8
        );
        this.frameParticleVoxelCache.put(voxelKey, visible ? CACHE_VISIBLE : CACHE_HIDDEN);
        if (!visible) {
            this.stats.recordParticleCulled();
        }
        return visible;
    }

    public void recordPartialCavitySection(long sectionKey, long builtCavityMask) {
        synchronized (this.partialCavitySections) {
            if (builtCavityMask == ~0L) {
                this.partialCavitySections.remove(sectionKey);
            } else {
                this.partialCavitySections.add(sectionKey);
            }
        }
    }

    public void removePartialCavitySection(long sectionKey) {
        synchronized (this.partialCavitySections) {
            this.partialCavitySections.remove(sectionKey);
        }
    }

    public boolean hasPartialCavitySections() {
        synchronized (this.partialCavitySections) {
            return !this.partialCavitySections.isEmpty();
        }
    }

    public LongArrayList snapshotPartialCavitySections() {
        synchronized (this.partialCavitySections) {
            if (this.partialCavitySections.isEmpty()) {
                return null;
            }
            return new LongArrayList(this.partialCavitySections);
        }
    }

    private static long packBlockPos(int bx, int by, int bz) {
        return (((long) bx & 0x3FFFFFFL) << 38)
                | (((long) bz & 0x3FFFFFFL) << 12)
                | ((long) by & 0xFFFL);
    }

    /**
     * Collision-free key for small boxes (span <= 3 in each axis) within normal world coordinates.
     * Uses 19 bits X, 19 bits Z, 12 bits Y, plus 6 bits for spans (56 bits total).
     */
    private static long packSmallBoxKey(int minBX, int minBY, int minBZ, int spanX, int spanY, int spanZ) {
        // Guard coordinates outside +/-262,143 by mixing upper bits cleanly
        long base = (((long) (minBX & 0x7FFFF)) << 37)
                | (((long) (minBZ & 0x7FFFF)) << 18)
                | (((long) (minBY & 0xFFF)) << 6)
                | ((long) (spanX & 3) << 4)
                | ((long) (spanY & 3) << 2)
                | ((long) (spanZ & 3));
        long highMix = ((long) (minBX >> 19) * 0x9E3779B97F4A7C15L) ^ ((long) (minBZ >> 19) * 0xBF58476D1CE4E5B9L);
        return base ^ (highMix << 56);
    }
}
