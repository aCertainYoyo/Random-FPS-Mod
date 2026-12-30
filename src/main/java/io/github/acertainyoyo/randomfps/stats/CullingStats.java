package io.github.acertainyoyo.randomfps.stats;

/**
 * Lightweight frame-by-frame culling telemetry for the F3 debug screen and optional HUD overlay.
 */
public final class CullingStats {
    public record Snapshot(
            int visibleSections,
            int nearbySectionsCulled,
            int deferredSectionBuilds,
            int faceBucketsChecked,
            int faceBucketsCulled,
            int entitiesTested,
            int entitiesCulledSection,
            int entitiesCulledRaycast,
            int entitiesCulledCache,
            int blockEntitiesTested,
            int blockEntitiesCulled,
            int particlesTested,
            int particlesCulled,
            int chunksUnloaded
    ) {
        public static final Snapshot EMPTY = new Snapshot(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        public int totalEntitiesCulled() {
            return this.entitiesCulledSection + this.entitiesCulledRaycast + this.entitiesCulledCache;
        }
    }

    private volatile Snapshot lastFrame = Snapshot.EMPTY;

    private int visibleSections;
    private volatile int nearbySectionsCulled;
    private int deferredSectionBuilds;
    private int faceBucketsChecked;
    private int faceBucketsCulled;
    private int entitiesTested;
    private int entitiesCulledSection;
    private int entitiesCulledRaycast;
    private int entitiesCulledCache;
    private int blockEntitiesTested;
    private int blockEntitiesCulled;
    private int particlesTested;
    private int particlesCulled;
    private int chunksUnloaded;

    public void finishFrameAndReset(int currentVisibleSections) {
        this.lastFrame = new Snapshot(
                currentVisibleSections,
                this.nearbySectionsCulled,
                this.deferredSectionBuilds,
                this.faceBucketsChecked,
                this.faceBucketsCulled,
                this.entitiesTested,
                this.entitiesCulledSection,
                this.entitiesCulledRaycast,
                this.entitiesCulledCache,
                this.blockEntitiesTested,
                this.blockEntitiesCulled,
                this.particlesTested,
                this.particlesCulled,
                this.chunksUnloaded
        );
        this.visibleSections = currentVisibleSections;
        this.deferredSectionBuilds = 0;
        this.faceBucketsChecked = 0;
        this.faceBucketsCulled = 0;
        this.entitiesTested = 0;
        this.entitiesCulledSection = 0;
        this.entitiesCulledRaycast = 0;
        this.entitiesCulledCache = 0;
        this.blockEntitiesTested = 0;
        this.blockEntitiesCulled = 0;
        this.particlesTested = 0;
        this.particlesCulled = 0;
        this.chunksUnloaded = 0;
    }

    public Snapshot getLastFrame() {
        return this.lastFrame;
    }

    public void setNearbySectionsCulled(int count) {
        this.nearbySectionsCulled = count;
    }

    public void recordDeferredBuild() {
        this.deferredSectionBuilds++;
    }

    public void recordFaceBuckets(int checked, int culled) {
        this.faceBucketsChecked += checked;
        this.faceBucketsCulled += culled;
    }

    public void recordEntityTested() {
        this.entitiesTested++;
    }

    public void recordEntityCulledBySection() {
        this.entitiesCulledSection++;
    }

    public void recordEntityCulledByRaycast() {
        this.entitiesCulledRaycast++;
    }

    public void recordEntityCulledByCache() {
        this.entitiesCulledCache++;
    }

    public void recordBlockEntityTested() {
        this.blockEntitiesTested++;
    }

    public void recordBlockEntityCulled() {
        this.blockEntitiesCulled++;
    }

    public void recordParticleTested() {
        this.particlesTested++;
    }

    public void recordParticleCulled() {
        this.particlesCulled++;
    }

    public void recordChunksUnloaded(int count) {
        this.chunksUnloaded += count;
    }

    public String formatF3Line(boolean enabled) {
        if (!enabled) {
            return "RandomFPS: OFF";
        }
        Snapshot s = this.lastFrame;
        return String.format(
                "RandomFPS: Sec=%d (-%d near, -%d defer) | Faces -%d/%d | Ent -%d/%d (sec:%d ray:%d) | BE -%d/%d | Ptcl -%d/%d",
                s.visibleSections(),
                s.nearbySectionsCulled(),
                s.deferredSectionBuilds(),
                s.faceBucketsCulled(),
                s.faceBucketsChecked(),
                s.totalEntitiesCulled(),
                s.entitiesTested(),
                s.entitiesCulledSection(),
                s.entitiesCulledRaycast() + s.entitiesCulledCache(),
                s.blockEntitiesCulled(),
                s.blockEntitiesTested(),
                s.particlesCulled(),
                s.particlesTested()
        );
    }
}
