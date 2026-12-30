# Random FPS Mod

A Fabric client-side performance mod for **Minecraft 26.1.x (26.1.2)** with deep **Sodium 0.9.4+** renderer integration that aggressively culls anything you cannot see — sealed underground caves, unseen block faces, and hidden entities, block entities, and particles.

## What It Does

1. **Strict Camera-Cavity Cave Culling (`OcclusionCullerMixin`)**
   - Tracks a compact 512-byte (`long[64]`) opaque-block bitset and connected air-cavity partition for every loaded `16×16×16` chunk section.
   - Masks Sodium's origin section outgoing directions in `initWithinWorld` to **only** the boundary faces actually reachable from your camera's exact air cavity (so a solid floor inside your chunk section can never leak visibility down into caves).
   - Filters Sodium's `addNearbySections` through exact `3×3×3` camera-cavity reachability instead of forcing all 26 surrounding sections visible through solid floors and walls.

2. **Empty-Cave Entity Leak Fix (`RenderSectionManagerMixin`, `VisibleSectionTracker`)**
   - Records every reachable section visited by Sodium's occlusion graph — **including empty air sections** — along with each section's incoming face mask.
   - Fixes Sodium's `isSectionEmpty -> true` fallback so mobs standing inside large hollow underground caves (pure-air sections) are culled in **O(1)** while flying mobs in the open sky stay 100% visible.

3. **Exact Per-Facing Tight Face Culling (`DefaultChunkRendererMixin`, `BlockRendererMixin`)**
   - Records the tight per-facing quad plane bounds (`SectionFaceBounds`) for all 6 cardinal `ModelQuadFacing` buckets during chunk compilation.
   - Replaces Sodium's loose `±3` block section-wide margin with exact double-precision camera-plane culling (`camY < maxNegY`, etc.), eliminating unseen underside and away-facing block faces before GPU draw submission while keeping Sodium's `MultiDrawBatch` caching intact for distant regions.

4. **Top-Layer / Sealed-Cavity Meshing & Deferred Cave Builds (`ChunkBuilderMeshingTaskMixin`, `AbstractBlockRenderContextMixin`)**
   - Skips emitting faces bordering completely enclosed rock pockets or currently-unreachable underground cave cavities inside partially visible surface sections — and automatically triggers an urgent rebuild the instant a skipped cavity becomes reachable (for example when digging down or finding a cave entrance).
   - Defers compiling and uploading GPU meshes for completely unreachable underground sections until they become visible.
   - Optional interior leaf-to-leaf culling in Fancy/Cutout graphics mode.

5. **Instant Chunk Loading & Instant Out-of-Range Unloading (`ChunkBatchSizeCalculatorMixin`, `PlayerChunkSenderMixin`, `ClientLevelMixin`, `ClientChunkCacheMixin`, `ChunkMapMixin`, `ChunkBuilderMixin`, `RenderSectionManagerMixin`, `RenderSectionMixin`, `BlockRendererMixin`)**
   - **Zero delivery & lighting stalls**: Uncaps client chunk batch requests (`64 chunks/tick`), eliminates vanilla's singleplayer negative-`batchQuota` chunk-sending stall, and drains `ClientLevel.lightUpdateQueue` completely every frame instead of trickling 10% per frame.
   - **Instant pop-in & full-speed GPU streaming**: Scales chunk-builder workers, expands worker queue lookahead and GPU upload/staging budgets, enables full-distance immediate chunk presentation (`patchMarkPresent`), disables slow chunk fade-in, and skips 6-neighbor buried solid cubes during meshing.
   - **Instant out-of-render-distance unloading**: Immediately evicts chunks strictly outside render distance from `ClientChunkCache`, Sodium's `ChunkTracker`/`RenderSectionManager` (cancelling dead builds & freeing GPU VRAM immediately), `VoxelOcclusionGrid`, and singleplayer's `ChunkMap.unloadQueue`.

6. **3-Tier Entity, Block Entity & Particle Occlusion Culling (`LevelExtractorMixin`, `SodiumWorldRendererMixin`, `QuadParticleGroupMixin`)**
   - **Tier 1 (O(1))**: Instant rejection if every section/cavity overlapped by an entity, block entity, or particle is unreachable (rejects 10,000+ mobs in a superflat cave in microseconds before `EntityRenderDispatcher` or state extraction runs).
   - **Tier 2 (Per-Frame Spatial Cache)**: Deduplicates visibility tests for dense hidden mob crowds sharing quantized block boxes.
   - **Tier 3 (Zero-Allocation 3D DDA Voxel Raycaster)**: Conservative 15-point Amanatides-Woo DDA raycast over `VoxelOcclusionGrid`'s opaque bitsets with per-entity last-visible-point hints so visible mobs exit on ray #1 and peeking mobs stay visible.

## Controls & Configuration

- **Native Sodium Video Settings**: Open **Options → Video Settings → Random FPS** to toggle every feature individually and adjust `Max Voxel Raycast Distance`.
- **Keybindings** (customizable in Controls under *Random FPS Mod*):
  - `K` — Toggle Top-Layer Culling ON/OFF live (triggers instant renderer refresh for easy A/B FPS comparisons).
  - `\` — Toggle the live compact Culling Debug HUD.
- **F3 Debug Screen**: Appends a live `RandomFPS:` telemetry line showing visible sections, culled nearby/deferred sections, culled face buckets, and culled entities/block entities/particles.
- **Config file**: `config/random-fps-mod.json`

## Requirements

- Minecraft **26.1.2** (`26.1.x`)
- Fabric Loader **0.18.4+** (built with `0.20.1`)
- Sodium **0.9.4+mc26.1.2** (required)
- Java **25**

## Building from Source

```bash
./gradlew build
```

The built mod JAR will be written to `build/libs/random-fps-mod-<version>.jar`.
