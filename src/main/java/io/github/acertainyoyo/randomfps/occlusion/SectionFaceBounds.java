package io.github.acertainyoyo.randomfps.occlusion;

/**
 * Exact per-facing geometry bounds for a 16x16x16 chunk section (in section-local coordinates).
 *
 * <p>For each of the 6 cardinal facing buckets in Sodium's {@code ModelQuadFacing}:
 * <ul>
 *   <li>{@code POS_X}: visible iff {@code localCamX > minPosX - EPS}</li>
 *   <li>{@code NEG_X}: visible iff {@code localCamX < maxNegX + EPS}</li>
 *   <li>{@code POS_Y}: visible iff {@code localCamY > minPosY - EPS}</li>
 *   <li>{@code NEG_Y}: visible iff {@code localCamY < maxNegY + EPS}</li>
 *   <li>{@code POS_Z}: visible iff {@code localCamZ > minPosZ - EPS}</li>
 *   <li>{@code NEG_Z}: visible iff {@code localCamZ < maxNegZ + EPS}</li>
 * </ul>
 *
 * <p>This eliminates Sodium's loose +/-3 block margin and full 0..16 section bounds,
 * so standing on top of a flat floor layer (e.g. grass at local y=0..1 with camera eye at y=2.62)
 * guarantees {@code NEG_Y} (underside) faces are 100% culled before GPU draw submission.
 */
public final class SectionFaceBounds {
    // Ordinals matching net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing
    public static final int FACING_POS_X = 0;
    public static final int FACING_POS_Y = 1;
    public static final int FACING_POS_Z = 2;
    public static final int FACING_NEG_X = 3;
    public static final int FACING_NEG_Y = 4;
    public static final int FACING_NEG_Z = 5;
    public static final int FACING_UNASSIGNED = 6;

    public static final double CAMERA_PLANE_EPSILON = 0.025;

    public static final SectionFaceBounds FULL_SECTION = new SectionFaceBounds(
            0.0f, 16.0f, 0.0f, 16.0f, 0.0f, 16.0f, 0x7F
    );

    public static final SectionFaceBounds EMPTY = new SectionFaceBounds(
            Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
            Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
            Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
            0
    );

    private final float minPosX;
    private final float maxNegX;
    private final float minPosY;
    private final float maxNegY;
    private final float minPosZ;
    private final float maxNegZ;
    private final int presentFacesMask;

    public SectionFaceBounds(
            float minPosX,
            float maxNegX,
            float minPosY,
            float maxNegY,
            float minPosZ,
            float maxNegZ,
            int presentFacesMask
    ) {
        this.minPosX = minPosX;
        this.maxNegX = maxNegX;
        this.minPosY = minPosY;
        this.maxNegY = maxNegY;
        this.minPosZ = minPosZ;
        this.maxNegZ = maxNegZ;
        this.presentFacesMask = presentFacesMask;
    }

    /**
     * Computes the exact bitmask of visible {@code ModelQuadFacing} buckets given the camera's
     * double-precision coordinates relative to the section's world origin
     * ({@code camX - sectionOriginX}, etc.).
     */
    public int computeVisibleFaceMask(double localCamX, double localCamY, double localCamZ) {
        int mask = this.presentFacesMask & (1 << FACING_UNASSIGNED);

        if ((this.presentFacesMask & (1 << FACING_POS_X)) != 0 && localCamX > this.minPosX - CAMERA_PLANE_EPSILON) {
            mask |= (1 << FACING_POS_X);
        }
        if ((this.presentFacesMask & (1 << FACING_NEG_X)) != 0 && localCamX < this.maxNegX + CAMERA_PLANE_EPSILON) {
            mask |= (1 << FACING_NEG_X);
        }
        if ((this.presentFacesMask & (1 << FACING_POS_Y)) != 0 && localCamY > this.minPosY - CAMERA_PLANE_EPSILON) {
            mask |= (1 << FACING_POS_Y);
        }
        if ((this.presentFacesMask & (1 << FACING_NEG_Y)) != 0 && localCamY < this.maxNegY + CAMERA_PLANE_EPSILON) {
            mask |= (1 << FACING_NEG_Y);
        }
        if ((this.presentFacesMask & (1 << FACING_POS_Z)) != 0 && localCamZ > this.minPosZ - CAMERA_PLANE_EPSILON) {
            mask |= (1 << FACING_POS_Z);
        }
        if ((this.presentFacesMask & (1 << FACING_NEG_Z)) != 0 && localCamZ < this.maxNegZ + CAMERA_PLANE_EPSILON) {
            mask |= (1 << FACING_NEG_Z);
        }

        return mask;
    }

    public int getPresentFacesMask() {
        return this.presentFacesMask;
    }

    public float getMinPosX() {
        return this.minPosX;
    }

    public float getMaxNegX() {
        return this.maxNegX;
    }

    public float getMinPosY() {
        return this.minPosY;
    }

    public float getMaxNegY() {
        return this.maxNegY;
    }

    public float getMinPosZ() {
        return this.minPosZ;
    }

    public float getMaxNegZ() {
        return this.maxNegZ;
    }

    public static final class Builder {
        private float minPosX = Float.POSITIVE_INFINITY;
        private float maxNegX = Float.NEGATIVE_INFINITY;
        private float minPosY = Float.POSITIVE_INFINITY;
        private float maxNegY = Float.NEGATIVE_INFINITY;
        private float minPosZ = Float.POSITIVE_INFINITY;
        private float maxNegZ = Float.NEGATIVE_INFINITY;
        private int presentFacesMask = 0;
        private boolean forceFullSection = false;

        public void reset() {
            this.minPosX = Float.POSITIVE_INFINITY;
            this.maxNegX = Float.NEGATIVE_INFINITY;
            this.minPosY = Float.POSITIVE_INFINITY;
            this.maxNegY = Float.NEGATIVE_INFINITY;
            this.minPosZ = Float.POSITIVE_INFINITY;
            this.maxNegZ = Float.NEGATIVE_INFINITY;
            this.presentFacesMask = 0;
            this.forceFullSection = false;
        }

        public void markFullSection() {
            this.forceFullSection = true;
        }

        public void recordBlockVolume(int lx, int ly, int lz) {
            float x0 = lx;
            float x1 = lx + 1.0f;
            float y0 = ly;
            float y1 = ly + 1.0f;
            float z0 = lz;
            float z1 = lz + 1.0f;

            if (x1 < this.minPosX) this.minPosX = x1;
            if (x0 > this.maxNegX) this.maxNegX = x0;
            if (y1 < this.minPosY) this.minPosY = y1;
            if (y0 > this.maxNegY) this.maxNegY = y0;
            if (z1 < this.minPosZ) this.minPosZ = z1;
            if (z0 > this.maxNegZ) this.maxNegZ = z0;

            this.presentFacesMask |= 0x7F;
        }

        public void recordQuad(
                int facingOrdinal,
                float x0, float y0, float z0,
                float x1, float y1, float z1,
                float x2, float y2, float z2,
                float x3, float y3, float z3
        ) {
            if (facingOrdinal < 0 || facingOrdinal > FACING_UNASSIGNED) {
                this.presentFacesMask |= (1 << FACING_UNASSIGNED);
                return;
            }
            this.presentFacesMask |= (1 << facingOrdinal);
            switch (facingOrdinal) {
                case FACING_POS_X -> {
                    float min = Math.min(Math.min(x0, x1), Math.min(x2, x3));
                    if (min < this.minPosX) this.minPosX = min;
                }
                case FACING_NEG_X -> {
                    float max = Math.max(Math.max(x0, x1), Math.max(x2, x3));
                    if (max > this.maxNegX) this.maxNegX = max;
                }
                case FACING_POS_Y -> {
                    float min = Math.min(Math.min(y0, y1), Math.min(y2, y3));
                    if (min < this.minPosY) this.minPosY = min;
                }
                case FACING_NEG_Y -> {
                    float max = Math.max(Math.max(y0, y1), Math.max(y2, y3));
                    if (max > this.maxNegY) this.maxNegY = max;
                }
                case FACING_POS_Z -> {
                    float min = Math.min(Math.min(z0, z1), Math.min(z2, z3));
                    if (min < this.minPosZ) this.minPosZ = min;
                }
                case FACING_NEG_Z -> {
                    float max = Math.max(Math.max(z0, z1), Math.max(z2, z3));
                    if (max > this.maxNegZ) this.maxNegZ = max;
                }
                default -> {
                    // UNASSIGNED cannot be directionally culled
                }
            }
        }

        public SectionFaceBounds build() {
            if (this.forceFullSection) {
                return FULL_SECTION;
            }
            if (this.presentFacesMask == 0) {
                return EMPTY;
            }
            return new SectionFaceBounds(
                    this.minPosX, this.maxNegX,
                    this.minPosY, this.maxNegY,
                    this.minPosZ, this.maxNegZ,
                    this.presentFacesMask
            );
        }
    }
}
