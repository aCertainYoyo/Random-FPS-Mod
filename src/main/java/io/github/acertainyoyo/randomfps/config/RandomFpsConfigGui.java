package io.github.acertainyoyo.randomfps.config;

import io.github.acertainyoyo.randomfps.RandomFpsMod;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.StorageEventHandler;
import net.caffeinemc.mods.sodium.api.config.option.OptionFlag;
import net.caffeinemc.mods.sodium.api.config.option.OptionImpact;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Integrates Random FPS Mod's settings directly into Sodium's native Video Settings screen.
 */
public final class RandomFpsConfigGui implements ConfigEntryPoint {
    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(RandomFpsMod.MOD_ID, path);
    }

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        RandomFpsConfig config = RandomFpsMod.getConfig();
        StorageEventHandler save = config::save;

        var page = builder.createOptionPage()
                .setName(Component.translatable("randomfps.options.page.title"));

        page.addOption(
                builder.createBooleanOption(id("enabled"))
                        .setName(Component.translatable("randomfps.options.enabled.name"))
                        .setTooltip(Component.translatable("randomfps.options.enabled.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.enabled = v, () -> config.enabled)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("strict_cave_culling"))
                        .setName(Component.translatable("randomfps.options.strict_cave_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.strict_cave_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.strictCaveCulling = v, () -> config.strictCaveCulling)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_UPDATE)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("strict_empty_section_culling"))
                        .setName(Component.translatable("randomfps.options.strict_empty_section_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.strict_empty_section_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.strictEmptySectionEntityCulling = v, () -> config.strictEmptySectionEntityCulling)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("tight_face_culling"))
                        .setName(Component.translatable("randomfps.options.tight_face_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.tight_face_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.tightFaceCulling = v, () -> config.tightFaceCulling)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_UPDATE)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("sealed_cavity_mesh_culling"))
                        .setName(Component.translatable("randomfps.options.sealed_cavity_mesh_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.sealed_cavity_mesh_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.sealedCavityMeshCulling = v, () -> config.sealedCavityMeshCulling)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("fast_chunk_loading"))
                        .setName(Component.translatable("randomfps.options.fast_chunk_loading.name"))
                        .setTooltip(Component.translatable("randomfps.options.fast_chunk_loading.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.fastChunkLoading = v, () -> config.fastChunkLoading)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("instant_chunk_loading"))
                        .setName(Component.translatable("randomfps.options.instant_chunk_loading.name"))
                        .setTooltip(Component.translatable("randomfps.options.instant_chunk_loading.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.instantChunkLoading = v, () -> config.instantChunkLoading)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("instant_chunk_unloading"))
                        .setName(Component.translatable("randomfps.options.instant_chunk_unloading.name"))
                        .setTooltip(Component.translatable("randomfps.options.instant_chunk_unloading.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.instantChunkUnloading = v, () -> config.instantChunkUnloading)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("fast_buried_block_skip"))
                        .setName(Component.translatable("randomfps.options.fast_buried_block_skip.name"))
                        .setTooltip(Component.translatable("randomfps.options.fast_buried_block_skip.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.fastBuriedBlockSkip = v, () -> config.fastBuriedBlockSkip)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createIntegerOption(id("chunk_load_speed_boost"))
                        .setName(Component.translatable("randomfps.options.chunk_load_speed_boost.name"))
                        .setTooltip(Component.translatable("randomfps.options.chunk_load_speed_boost.tooltip"))
                        .setDefaultValue(4)
                        .setRange(1, 8, 1)
                        .setValueFormatter(v -> Component.literal(v + "x"))
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.chunkLoadSpeedBoost = v, () -> config.chunkLoadSpeedBoost)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("defer_occluded_builds"))
                        .setName(Component.translatable("randomfps.options.defer_occluded_builds.name"))
                        .setTooltip(Component.translatable("randomfps.options.defer_occluded_builds.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding(v -> config.deferOccludedChunkBuilds = v, () -> config.deferOccludedChunkBuilds)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_UPDATE)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("entity_voxel_culling"))
                        .setName(Component.translatable("randomfps.options.entity_voxel_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.entity_voxel_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.entityVoxelCulling = v, () -> config.entityVoxelCulling)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("block_entity_voxel_culling"))
                        .setName(Component.translatable("randomfps.options.block_entity_voxel_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.block_entity_voxel_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.HIGH)
                        .setBinding(v -> config.blockEntityVoxelCulling = v, () -> config.blockEntityVoxelCulling)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("particle_voxel_culling"))
                        .setName(Component.translatable("randomfps.options.particle_voxel_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.particle_voxel_culling.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding(v -> config.particleVoxelCulling = v, () -> config.particleVoxelCulling)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("aggressive_leaf_culling"))
                        .setName(Component.translatable("randomfps.options.aggressive_leaf_culling.name"))
                        .setTooltip(Component.translatable("randomfps.options.aggressive_leaf_culling.tooltip"))
                        .setDefaultValue(false)
                        .setImpact(OptionImpact.MEDIUM)
                        .setBinding(v -> config.aggressiveLeafCulling = v, () -> config.aggressiveLeafCulling)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_RELOAD)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("cull_named_entities"))
                        .setName(Component.translatable("randomfps.options.cull_named_entities.name"))
                        .setTooltip(Component.translatable("randomfps.options.cull_named_entities.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.LOW)
                        .setBinding(v -> config.cullNamedEntities = v, () -> config.cullNamedEntities)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("disable_in_spectator"))
                        .setName(Component.translatable("randomfps.options.disable_in_spectator.name"))
                        .setTooltip(Component.translatable("randomfps.options.disable_in_spectator.tooltip"))
                        .setDefaultValue(true)
                        .setImpact(OptionImpact.LOW)
                        .setBinding(v -> config.disableInSpectator = v, () -> config.disableInSpectator)
                        .setFlags(OptionFlag.REQUIRES_RENDERER_UPDATE)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createIntegerOption(id("max_raycast_distance"))
                        .setName(Component.translatable("randomfps.options.max_raycast_distance.name"))
                        .setTooltip(Component.translatable("randomfps.options.max_raycast_distance.tooltip"))
                        .setDefaultValue(128)
                        .setRange(32, 512, 16)
                        .setValueFormatter(v -> Component.literal(v + " blocks"))
                        .setImpact(OptionImpact.LOW)
                        .setBinding(v -> config.maxRaycastDistance = v, () -> config.maxRaycastDistance)
                        .setStorageHandler(save)
        );

        page.addOption(
                builder.createBooleanOption(id("show_debug_overlay"))
                        .setName(Component.translatable("randomfps.options.show_debug_overlay.name"))
                        .setTooltip(Component.translatable("randomfps.options.show_debug_overlay.tooltip"))
                        .setDefaultValue(false)
                        .setImpact(OptionImpact.LOW)
                        .setBinding(v -> config.showDebugOverlay = v, () -> config.showDebugOverlay)
                        .setStorageHandler(save)
        );

        builder.registerOwnModOptions()
                .setColorTheme(builder.createColorTheme().setBaseThemeRGB(0x2ECC71))
                .addPage(page);
    }
}
