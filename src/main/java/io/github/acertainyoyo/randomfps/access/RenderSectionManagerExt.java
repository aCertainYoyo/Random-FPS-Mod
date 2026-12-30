package io.github.acertainyoyo.randomfps.access;

/**
 * Duck interface implemented on Sodium's {@code RenderSectionManager} via {@code RenderSectionManagerMixin}.
 */
public interface RenderSectionManagerExt {
    /**
     * Ensures the <=27 sections in the camera's immediate 3x3x3 neighborhood have up-to-date
     * occlusion bitsets (scanning only missing mixed sections on section boundary crossings).
     */
    void randomfps$ensureCameraNeighborhoodScanned(int camSX, int camSY, int camSZ);
}
