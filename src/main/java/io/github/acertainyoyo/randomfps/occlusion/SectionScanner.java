package io.github.acertainyoyo.randomfps.occlusion;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Arrays;

/**
 * Fast palette-aware scanner converting Minecraft's {@link LevelChunkSection} into an immutable
 * {@link SectionOcclusionData}.
 */
public final class SectionScanner {
    private static final ThreadLocal<long[]> SCRATCH_BITS = ThreadLocal.withInitial(() -> new long[64]);

    private SectionScanner() {
    }

    /**
     * O(palette_size) (~30 ns) fast check that NEVER iterates all 4,096 blocks.
     *
     * @return {@link SectionOcclusionData#ALL_AIR}, {@link SectionOcclusionData#ALL_SOLID},
     *         or {@code null} if the section contains a mix of opaque and non-opaque blocks
     *         (in which case Sodium's multi-threaded {@code ChunkBuilderMeshingTask} populates
     *         the bitset for free on a worker thread!).
     */
    public static SectionOcclusionData scanPaletteFastOnly(LevelChunkSection section) {
        if (section == null || section.hasOnlyAir()) {
            return SectionOcclusionData.ALL_AIR;
        }
        if (!section.maybeHas(BlockState::isSolidRender)) {
            return SectionOcclusionData.ALL_AIR;
        }
        if (!section.maybeHas(state -> !state.isSolidRender())) {
            return SectionOcclusionData.ALL_SOLID;
        }
        return null;
    }

    /**
     * Full section scan — ONLY invoked on demand for the <=27 sections in the camera's
     * immediate 3x3x3 neighborhood when they haven't been meshed by worker threads yet.
     */
    public static SectionOcclusionData scan(LevelChunkSection section) {
        SectionOcclusionData fast = scanPaletteFastOnly(section);
        if (fast != null) {
            return fast;
        }

        long[] bits = SCRATCH_BITS.get();
        Arrays.fill(bits, 0L);
        int opaqueCount = 0;

        for (int ly = 0; ly < 16; ly++) {
            int yBase = ly << 8;
            for (int lz = 0; lz < 16; lz++) {
                int yzBase = yBase | (lz << 4);
                for (int lx = 0; lx < 16; lx++) {
                    if (section.getBlockState(lx, ly, lz).isSolidRender()) {
                        int idx = yzBase | lx;
                        bits[idx >>> 6] |= (1L << (idx & 63));
                        opaqueCount++;
                    }
                }
            }
        }

        return SectionOcclusionData.fromOpaqueBits(bits, opaqueCount);
    }
}
