package io.github.acertainyoyo.randomfps.occlusion;

import java.util.Arrays;

/**
 * Per-worker-thread context active while Sodium's {@code ChunkBuilderMeshingTask} compiles a
 * 16x16x16 chunk section on a background thread.
 *
 * <p>Accumulates three zero-allocation pieces of data for the section being compiled:
 * <ol>
 *   <li>{@link #opaqueBits} / {@link #opaqueCount}: captured for FREE from Sodium's
 *       {@code DirectionalVisGraph.setOpaque} calls and published into {@link VoxelOcclusionGrid}
 *       with zero main-thread scanning and zero eager BFS!</li>
 *   <li>{@link SectionFaceBounds.Builder}: exact tight quad bounds per {@code ModelQuadFacing}.</li>
 *   <li>Sealed-cavity meshing filter: skips block faces bordering 100%-enclosed rock bubbles or
 *       unreachable cavities sealed beneath a full solid horizontal layer, without triggering
 *       double-meshing stalls on normal hills or arches.</li>
 * </ol>
 */
public final class MeshingThreadContext {
    private static final ThreadLocal<MeshingThreadContext> CURRENT =
            ThreadLocal.withInitial(MeshingThreadContext::new);

    private boolean active;
    private int originX;
    private int originY;
    private int originZ;
    private final SectionFaceBounds.Builder faceBoundsBuilder = new SectionFaceBounds.Builder();

    private final long[] opaqueBits = new long[64];
    private int opaqueCount;

    private boolean sealedCavityFilterEnabled;
    private boolean canCullBoundaryCavities;
    private SectionOcclusionData sectionData;
    private long reachableCavityMask = ~0L;
    private long builtCavityMask = ~0L;
    private boolean skippedAnyReachableCandidate;

    public static MeshingThreadContext get() {
        return CURRENT.get();
    }

    public void begin(
            int originX,
            int originY,
            int originZ,
            SectionOcclusionData sectionData,
            long reachableCavityMask,
            boolean sealedCavityFilterEnabled
    ) {
        this.active = true;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.faceBoundsBuilder.reset();
        Arrays.fill(this.opaqueBits, 0L);
        this.opaqueCount = 0;

        this.sectionData = sectionData;
        this.reachableCavityMask = reachableCavityMask;
        // Only run cavity filtering when the section actually has enough solid blocks to form
        // an internal pocket or sealed horizontal layer — avoids lazy BFS on sparse tree/grass sections!
        this.sealedCavityFilterEnabled = sealedCavityFilterEnabled
                && sectionData != null
                && sectionData.getOpaqueCount() >= 6
                && !sectionData.isAllSolid();
        // Only cull boundary-touching cavities (e.g., giant cave under superflat grass) when a
        // full solid horizontal layer actually divides the section; this prevents false skips and
        // rebuild churn on normal hilly terrain during fast chunk loading.
        this.canCullBoundaryCavities = this.sealedCavityFilterEnabled
                && sectionData.hasSolidHorizontalLayer();
        this.builtCavityMask = ~0L;
        this.skippedAnyReachableCandidate = false;
    }

    public void end() {
        this.active = false;
        this.sectionData = null;
        this.sealedCavityFilterEnabled = false;
        this.canCullBoundaryCavities = false;
    }

    public boolean isActive() {
        return this.active;
    }

    public SectionFaceBounds.Builder getFaceBoundsBuilder() {
        return this.faceBoundsBuilder;
    }

    /**
     * Records a full solid block encountered during Sodium's background meshing loop (3 instructions).
     */
    public void recordOpaqueVoxel(int lx, int ly, int lz) {
        int idx = SectionOcclusionData.voxelIndex(lx, ly, lz);
        int word = idx >>> 6;
        long bit = 1L << (idx & 63);
        if ((this.opaqueBits[word] & bit) == 0L) {
            this.opaqueBits[word] |= bit;
            this.opaqueCount++;
        }
    }

    /**
     * Builds the compact lazy {@link SectionOcclusionData} captured during this worker thread's mesh pass.
     */
    public SectionOcclusionData finishOpaqueData() {
        return SectionOcclusionData.fromOpaqueBits(this.opaqueBits, this.opaqueCount);
    }

    /**
     * Checks whether a block face whose adjacent air/transparent voxel is at world position
     * {@code (neighborWX, neighborWY, neighborWZ)} faces a sealed rock pocket or a sealed
     * below-floor cavity and should be skipped during meshing.
     */
    public boolean shouldSkipFaceIntoNeighbor(int neighborWX, int neighborWY, int neighborWZ) {
        if (!this.active || !this.sealedCavityFilterEnabled || this.sectionData == null) {
            return false;
        }

        int nlx = neighborWX - this.originX;
        int nly = neighborWY - this.originY;
        int nlz = neighborWZ - this.originZ;

        // Only filter neighbors strictly inside this 16x16x16 section
        if ((nlx | nly | nlz) < 0 || nlx >= 16 || nly >= 16 || nlz >= 16) {
            return false;
        }

        // Fast skip: if no solid horizontal layer AND not dense enough to enclose a pocket, skip cavity lookup
        if (!this.canCullBoundaryCavities && this.sectionData.getOpaqueCount() < 26) {
            return false;
        }

        int cavityId = this.sectionData.getCavityId(nlx, nly, nlz);
        if (cavityId == 0) {
            return false;
        }

        // Case A: 100% enclosed air bubble inside solid rock — impossible to see without breaking a block
        if (this.sectionData.isCavitySealedInternal(cavityId)) {
            return true;
        }

        // Case B: Unreachable cavity sealed beneath a full solid horizontal layer (e.g. superflat cave)
        if (this.canCullBoundaryCavities) {
            long bit = 1L << cavityId;
            if ((this.reachableCavityMask & bit) == 0L) {
                this.builtCavityMask &= ~bit;
                this.skippedAnyReachableCandidate = true;
                return true;
            }
        }

        return false;
    }

    public SectionFaceBounds finishFaceBounds() {
        return this.faceBoundsBuilder.build();
    }

    public long getBuiltCavityMask() {
        return this.skippedAnyReachableCandidate ? this.builtCavityMask : ~0L;
    }
}
