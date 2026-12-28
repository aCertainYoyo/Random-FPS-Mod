package io.github.acertainyoyo.randomfps.occlusion;

/**
 * Per-worker-thread context active while Sodium's {@code ChunkBuilderMeshingTask} compiles a
 * 16x16x16 chunk section.
 *
 * <p>Accumulates two zero-allocation pieces of data for the section being compiled:
 * <ol>
 *   <li>{@link SectionFaceBounds.Builder}: exact tight quad bounds per {@code ModelQuadFacing}.</li>
 *   <li>Sealed-cavity meshing filter: allows {@code AbstractBlockRenderContext} to skip block
 *       faces bordering completely enclosed or currently-unreachable underground cavities while
 *       tracking {@code builtCavityMask} so the section automatically rebuilds if any skipped
 *       cavity later becomes reachable.</li>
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

    private boolean sealedCavityFilterEnabled;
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

        this.sectionData = sectionData;
        this.reachableCavityMask = reachableCavityMask;
        this.sealedCavityFilterEnabled = sealedCavityFilterEnabled && sectionData != null && !sectionData.isAllAir();
        this.builtCavityMask = ~0L;
        this.skippedAnyReachableCandidate = false;
    }

    public void end() {
        this.active = false;
        this.sectionData = null;
        this.sealedCavityFilterEnabled = false;
    }

    public boolean isActive() {
        return this.active;
    }

    public SectionFaceBounds.Builder getFaceBoundsBuilder() {
        return this.faceBoundsBuilder;
    }

    /**
     * Checks whether a block face whose adjacent air/transparent voxel is at world position
     * {@code (neighborWX, neighborWY, neighborWZ)} faces a sealed or currently-unreachable
     * intra-section cavity and should be skipped during meshing.
     *
     * <p>Conservative guarantees:
     * <ul>
     *   <li>Faces bordering a DIFFERENT chunk section are never skipped here (cross-section
     *       visibility is handled dynamically by Sodium's occlusion graph + tight face bounds).</li>
     *   <li>Completely sealed internal pockets ({@code cavityFaceMask == 0}) are always safe to skip.</li>
     *   <li>Boundary-touching cavities that are unreachable right now are skipped ONLY when we
     *       clear their bit from {@link #builtCavityMask}, so the instant the cavity becomes
     *       reachable later, {@code RenderSectionManagerMixin} schedules an urgent rebuild!</li>
     * </ul>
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

        int cavityId = this.sectionData.getCavityId(nlx, nly, nlz);
        if (cavityId == 0) {
            return false;
        }

        // Case A: 100% enclosed air bubble inside solid rock — impossible to see without breaking a block
        if (this.sectionData.isCavitySealedInternal(cavityId)) {
            return true;
        }

        // Case B: Unreachable boundary-touching cavity (e.g., giant superflat cave underneath a grass floor
        // in the same 16x16x16 section). Skip meshing it and record its bit as unbuilt!
        long bit = 1L << cavityId;
        if ((this.reachableCavityMask & bit) == 0L) {
            this.builtCavityMask &= ~bit;
            this.skippedAnyReachableCandidate = true;
            return true;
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
