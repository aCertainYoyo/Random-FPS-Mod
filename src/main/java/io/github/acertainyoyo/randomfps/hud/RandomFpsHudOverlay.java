package io.github.acertainyoyo.randomfps.hud;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.stats.CullingStats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Compact optional live HUD overlay displaying real-time Random FPS Mod culling metrics.
 */
public final class RandomFpsHudOverlay {
    private static final int BG_COLOR = 0x99101418;
    private static final int TITLE_COLOR = 0xFF55FF88;
    private static final int TEXT_COLOR = 0xFFE6EDF3;
    private static final int MUTED_COLOR = 0xFF9BA8B4;

    private RandomFpsHudOverlay() {
    }

    public static void render(GuiGraphics graphics) {
        RandomFpsConfig cfg = RandomFpsMod.getConfig();
        if (!cfg.showDebugOverlay) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }

        Font font = mc.font;
        CullingStats.Snapshot s = RandomFpsMod.getEngine().getStats().getLastFrame();

        String header = cfg.enabled
                ? (RandomFpsMod.getEngine().isSpectatorRelaxed()
                    ? "Random FPS [SPECTATOR]"
                    : "Random FPS [ACTIVE]")
                : "Random FPS [OFF]";

        String line1 = String.format("Sections: %d vis | -%d near | -%d deferred",
                s.visibleSections(), s.nearbySectionsCulled(), s.deferredSectionBuilds());
        String line2 = String.format("Face Buckets: -%d / %d culled",
                s.faceBucketsCulled(), s.faceBucketsChecked());
        String line3 = String.format("Entities: -%d / %d (sec:%d ray:%d)",
                s.totalEntitiesCulled(), s.entitiesTested(),
                s.entitiesCulledSection(), s.entitiesCulledRaycast() + s.entitiesCulledCache());
        String line4 = String.format("BE: -%d/%d | Particles: -%d/%d",
                s.blockEntitiesCulled(), s.blockEntitiesTested(),
                s.particlesCulled(), s.particlesTested());

        int width = Math.max(
                Math.max(font.width(header), font.width(line1)),
                Math.max(Math.max(font.width(line2), font.width(line3)), font.width(line4))
        );

        int x = 6;
        int y = 6;
        int lineH = 10;
        int pad = 4;

        graphics.fill(x - pad, y - pad, x + width + pad, y + (lineH * 5) + pad - 1, BG_COLOR);
        graphics.drawString(font, header, x, y, cfg.enabled ? TITLE_COLOR : MUTED_COLOR, true);
        graphics.drawString(font, line1, x, y + lineH, TEXT_COLOR, true);
        graphics.drawString(font, line2, x, y + lineH * 2, TEXT_COLOR, true);
        graphics.drawString(font, line3, x, y + lineH * 3, TEXT_COLOR, true);
        graphics.drawString(font, line4, x, y + lineH * 4, TEXT_COLOR, true);
    }
}
