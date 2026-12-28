package io.github.acertainyoyo.randomfps.occlusion;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Fast palette-aware scanner converting Minecraft's {@link LevelChunkSection} into an immutable
 * {@link SectionOcclusionData}.
 */
public final class SectionScanner {
    private static final ThreadLocal<long[]> SCRATCH_BITS = ThreadLocal.withInitial(() -> new long[64]);

    private SectionScanner() {
    }

    public static SectionOcclusionData scan(LevelChunkSection section) {
        if (section == null || section.hasOnlyAir()) {
            return SectionOcclusionData.ALL_AIR;
        }
        // Palette-level O(palette_size) fast paths!
        if (!section.maybeHas(BlockState::isSolidRender)) {
            return SectionOcclusionData.ALL_AIR;
        }
        if (!section.maybeHas(state -> !state.isSolidRender())) {
            return SectionOcclusionData.ALL_SOLID;
        }

        long[] bits = SCRATCH_BITS.get();
        java.util.Arrays.fill(bits, 0L);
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
