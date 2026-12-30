package io.github.acertainyoyo.randomfps;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.acertainyoyo.randomfps.config.RandomFpsConfig;
import io.github.acertainyoyo.randomfps.occlusion.CullingEngine;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public final class RandomFpsMod implements ClientModInitializer {
    public static final String MOD_ID = "randomfps";
    public static final Logger LOGGER = LoggerFactory.getLogger("RandomFPS");

    private static RandomFpsConfig config;
    private static final CullingEngine ENGINE = new CullingEngine();

    public static KeyMapping.Category KEY_CATEGORY;
    public static KeyMapping TOGGLE_CULLING_KEY;
    public static KeyMapping TOGGLE_HUD_KEY;

    @Override
    public void onInitializeClient() {
        ensureConfigLoaded();
        ensureKeyMappingsCreated();
        LOGGER.info("Random FPS Mod initialized (strict top-layer & deep Sodium occlusion culling active)");
    }

    public static RandomFpsConfig getConfig() {
        ensureConfigLoaded();
        return config;
    }

    public static CullingEngine getEngine() {
        return ENGINE;
    }

    public static synchronized void ensureConfigLoaded() {
        if (config == null) {
            Path configPath = FabricLoader.getInstance().getConfigDir().resolve("random-fps-mod.json");
            config = RandomFpsConfig.load(configPath);
        }
    }

    public static synchronized void ensureKeyMappingsCreated() {
        if (KEY_CATEGORY == null) {
            KEY_CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "general"));
        }
        if (TOGGLE_CULLING_KEY == null) {
            TOGGLE_CULLING_KEY = new KeyMapping(
                    "key.randomfps.toggle_culling",
                    InputConstants.KEY_K,
                    KEY_CATEGORY
            );
        }
        if (TOGGLE_HUD_KEY == null) {
            TOGGLE_HUD_KEY = new KeyMapping(
                    "key.randomfps.toggle_hud",
                    InputConstants.KEY_BACKSLASH,
                    KEY_CATEGORY
            );
        }
    }

    public static void handleClientTick(Minecraft client) {
        if (TOGGLE_CULLING_KEY == null || TOGGLE_HUD_KEY == null) {
            return;
        }
        while (TOGGLE_CULLING_KEY.consumeClick()) {
            RandomFpsConfig cfg = getConfig();
            cfg.enabled = !cfg.enabled;
            cfg.save();
            triggerRendererRefresh();
            if (client.player != null) {
                client.player.displayClientMessage(Component.translatable(
                        cfg.enabled ? "randomfps.message.culling_enabled" : "randomfps.message.culling_disabled"
                ), true);
            }
        }
        while (TOGGLE_HUD_KEY.consumeClick()) {
            RandomFpsConfig cfg = getConfig();
            cfg.showDebugOverlay = !cfg.showDebugOverlay;
            cfg.save();
            if (client.player != null) {
                client.player.displayClientMessage(Component.translatable(
                        cfg.showDebugOverlay ? "randomfps.message.hud_enabled" : "randomfps.message.hud_disabled"
                ), true);
            }
        }
    }

    public static void triggerRendererRefresh() {
        SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
        if (renderer != null) {
            renderer.reload();
        }
    }
}
