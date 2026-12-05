package dev.riversandroots.worldgen;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.ecology.RiverEcology;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.feature.PlacedFeature;

public final class ModWorldGeneration {
    public static final RegistryKey<PlacedFeature> REED_BED_PATCH =
            RegistryKey.of(RegistryKeys.PLACED_FEATURE, RiversAndRoots.id("reed_bed_patch"));
    public static final RegistryKey<PlacedFeature> RIVER_TERRAIN =
            RegistryKey.of(RegistryKeys.PLACED_FEATURE, RiversAndRoots.id("river_terrain"));
    public static final RegistryKey<PlacedFeature> RIVER_HABITAT =
            RegistryKey.of(RegistryKeys.PLACED_FEATURE, RiversAndRoots.id("river_habitat"));
    public static final RegistryKey<PlacedFeature> WATER_VOLE_BURROW =
            RegistryKey.of(RegistryKeys.PLACED_FEATURE, RiversAndRoots.id("water_vole_burrow"));

    private ModWorldGeneration() {}

    public static void register() {
        RiverEcology.initialize();
        dev.riversandroots.restoration.woodland.WoodlandEcology.initialize();
        Registry.register(Registries.FEATURE, RiversAndRoots.id("reed_bed_patch"), new ReedBedFeature());
        BiomeModifications.addFeature(
                BiomeSelectors.includeByKey(BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP),
                GenerationStep.Feature.VEGETAL_DECORATION,
                REED_BED_PATCH);
        Registry.register(Registries.FEATURE, RiversAndRoots.id("river_terrain"), new RiverTerrainFeature());
        Registry.register(Registries.FEATURE, RiversAndRoots.id("river_habitat"), new RiverHabitatFeature());
        Registry.register(Registries.FEATURE, RiversAndRoots.id("water_vole_burrow"), new WaterVoleBurrowFeature());
        var rivers = BiomeSelectors.includeByKey(
                BiomeKeys.RIVER, BiomeKeys.FROZEN_RIVER, BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP);
        BiomeModifications.addFeature(rivers, GenerationStep.Feature.LOCAL_MODIFICATIONS, RIVER_TERRAIN);
        BiomeModifications.addFeature(rivers, GenerationStep.Feature.VEGETAL_DECORATION, RIVER_HABITAT);
        BiomeModifications.addFeature(
                BiomeSelectors.includeByKey(BiomeKeys.RIVER, BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP),
                GenerationStep.Feature.VEGETAL_DECORATION,
                WATER_VOLE_BURROW);
    }
}
