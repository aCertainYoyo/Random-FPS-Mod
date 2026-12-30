package io.github.acertainyoyo.randomfps.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Persistent configuration for Random FPS Mod, stored at {@code config/random-fps-mod.json}
 * and exposed natively in Sodium's Video Settings screen.
 */
public final class RandomFpsConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("RandomFPS");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean enabled = true;
    public boolean strictCaveCulling = true;
    public boolean strictEmptySectionEntityCulling = true;
    public boolean tightFaceCulling = true;
    public boolean sealedCavityMeshCulling = true;
    public boolean deferOccludedChunkBuilds = true;
    public boolean fastChunkLoading = true;
    public boolean instantChunkLoading = true;
    public boolean instantChunkUnloading = true;
    public boolean fastBuriedBlockSkip = true;
    public int chunkLoadSpeedBoost = 4;
    public boolean entityVoxelCulling = true;
    public boolean blockEntityVoxelCulling = true;
    public boolean particleVoxelCulling = true;
    public boolean aggressiveLeafCulling = false;
    public boolean cullNamedEntities = true;
    public boolean disableInSpectator = true;
    public int maxRaycastDistance = 128;
    public boolean showDebugOverlay = false;

    private transient Path configPath;

    public static RandomFpsConfig load(Path path) {
        RandomFpsConfig config = new RandomFpsConfig();
        if (Files.exists(path)) {
            try (Reader reader = Files.newBufferedReader(path)) {
                RandomFpsConfig loaded = GSON.fromJson(reader, RandomFpsConfig.class);
                if (loaded != null) {
                    config = loaded;
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to load Random FPS Mod config from {}, using defaults", path, e);
            }
        }
        config.configPath = path;
        config.clampValues();
        config.save();
        return config;
    }

    public void clampValues() {
        if (this.maxRaycastDistance < 32) {
            this.maxRaycastDistance = 32;
        } else if (this.maxRaycastDistance > 512) {
            this.maxRaycastDistance = 512;
        }
        if (this.chunkLoadSpeedBoost < 1) {
            this.chunkLoadSpeedBoost = 1;
        } else if (this.chunkLoadSpeedBoost > 8) {
            this.chunkLoadSpeedBoost = 8;
        }
    }

    public void save() {
        if (this.configPath == null) {
            return;
        }
        clampValues();
        try {
            Files.createDirectories(this.configPath.getParent());
            try (Writer writer = Files.newBufferedWriter(this.configPath)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to save Random FPS Mod config to {}", this.configPath, e);
        }
    }
}
