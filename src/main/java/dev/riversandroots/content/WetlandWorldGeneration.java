package dev.riversandroots.content;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.registry.*;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.feature.PlacedFeature;

public final class WetlandWorldGeneration {
    public static final RegistryKey<PlacedFeature> WETLAND_PATCH =
            RegistryKey.of(RegistryKeys.PLACED_FEATURE, RiversAndRoots.id("wetland_patch"));

    private WetlandWorldGeneration() {}

    public static void register() {
        Registry.register(Registries.FEATURE, RiversAndRoots.id("wetland_patch"), new WetlandPatchFeature());
        BiomeModifications.addFeature(
                BiomeSelectors.includeByKey(BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP),
                GenerationStep.Feature.VEGETAL_DECORATION,
                WETLAND_PATCH);
    }
}
