package dev.riversandroots;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Server-authoritative tuning. Restart the world/server after editing. */
public final class ModConfig {
    public int reedFishingRadius = 6;
    public double reedCatchRateBonus = 0.12;
    public double thrivingCatchRateBonus = 0.08;
    public double sparseCatchRatePenalty = 0.18;
    public int reedFishingLuckBonus = 1;
    public int watershedColumnsPerTick = 12;
    public int watershedRescanIntervalTicks = 1200;
    public int watershedPlayerChunkRadius = 1;
    public int watershedMaxQueuedChunks = 512;
    public int watershedMaxSavedChunks = 8192;
    public boolean thrivingWildlifeEnabled = true;
    public int wildlifePulseIntervalTicks = 400;
    public int maxNearbyFish = 12;
    public int maxNearbyHerons = 2;
    /** Covered banks can attract water voles in both newly generated and existing waterways. */
    public boolean waterVolesEnabled = true;

    public int waterVoleLocalPopulationCap = 6;
    /** Custom audio multipliers: 0 mutes this group, 1 is the gentle default, 2 is the maximum. */
    public double wildlifeSoundVolume = 1;

    public double fisheryCrewSoundVolume = 1;
    public double fisherySkiffSoundVolume = 1;
    public boolean heronFlightEnabled = true;
    public boolean heronNestingEnabled = true;
    public int heronEggHatchTicks = 6000;
    public int heronChickGrowthTicks = 12000;
    /**
     * The most herons within 24 blocks of each other (besides the limit of four per chunk). Nesting, hatching and
     * natural spawns stop at this many, and above it the birds that arrived last move on or leave.
     */
    public int maxNearbyNestingHerons = 4;
    /**
     * White-tailed eagles come to rivers where herons crowd, one to each 96 blocks, and take only the herons above
     * {@code maxNearbyNestingHerons}. Off, no new eagles arrive; eggs still work.
     */
    public boolean whiteTailedEaglesEnabled = true;

    public boolean habitatParticlesEnabled = true;
    /** Legacy 1.3 setting retained for old configuration files; table challenges use no hold timer. */
    public int restorationHoldTicks = 6000;

    public int restorationRange = 50;
    public int restorationColumnsPerTick = 128;
    public int restorationRescanTicks = 200;
    /** Local connected-river quality is the principal beaver settlement requirement. */
    public int beaverMinimumRiverQuality = 60;

    public int beaverQualityRange = 48;
    public int beaverConditionColumnsPerTick = 128;
    public int beaverLocalPopulationCap = 12;
    public int beaverSiteCandidates = 96;
    /** Shared cap on new animal A* searches per world tick; movement keeps ticking normally. */
    public int aiPathfindingBudgetPerWorldTick = 16;
    /** Optional aggregate counters; can also be enabled temporarily with /riversandroots performance start. */
    public boolean aiDiagnosticsEnabled = false;
    /**
     * Keep both landings of a working delivery route loaded, so cargo keeps moving while players are away. Boats
     * travel the river between them without loading it.
     */
    public boolean deliveryChunkLoading = true;
    /** Most chunks all delivery routes may keep loaded in one world at once. */
    public int deliveryMaxLoadedChunks = 64;
    /**
     * Let regular wagon and porter traffic wear ruts and footprints into grass, dirt, sand and gravel. The marks are
     * a thin overlay that grows back once the traffic stops; the ground block itself never changes.
     */
    public boolean pathWear = true;

    public static ModConfig load() {
        return load(FabricLoader.getInstance().getConfigDir().resolve("riversandroots.json"));
    }

    static ModConfig load(Path path) {
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        ModConfig config = new ModConfig();
        boolean write = !Files.exists(path);
        if (!write) {
            try {
                JsonObject json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                ModConfig parsed = gson.fromJson(json, ModConfig.class);
                if (parsed != null) config = parsed;
                // Options added by an update are filled from defaults; write them out so players can find them.
                write = gson.toJsonTree(config).getAsJsonObject().keySet().stream()
                        .anyMatch(key -> !json.has(key));
            } catch (IOException | RuntimeException ex) {
                RiversAndRoots.LOGGER.warn(
                        "Could not read {}; using safe defaults. The existing file is preserved.", path, ex);
            }
        }
        config.validate();
        if (write) {
            try {
                Files.createDirectories(path.getParent());
                Files.writeString(path, gson.toJson(config) + "\n");
            } catch (IOException ex) {
                RiversAndRoots.LOGGER.warn("Could not write configuration {}", path, ex);
            }
        }
        return config;
    }

    private void validate() {
        reedFishingRadius = clamp(reedFishingRadius, 1, 12);
        reedCatchRateBonus = clamp(reedCatchRateBonus, 0, 0.45);
        thrivingCatchRateBonus = clamp(thrivingCatchRateBonus, 0, 0.30);
        sparseCatchRatePenalty = clamp(sparseCatchRatePenalty, 0, 0.75);
        reedFishingLuckBonus = clamp(reedFishingLuckBonus, 0, 3);
        watershedColumnsPerTick = clamp(watershedColumnsPerTick, 1, 64);
        watershedRescanIntervalTicks = clamp(watershedRescanIntervalTicks, 200, 12000);
        watershedPlayerChunkRadius = clamp(watershedPlayerChunkRadius, 0, 3);
        watershedMaxQueuedChunks = clamp(watershedMaxQueuedChunks, 32, 2048);
        watershedMaxSavedChunks = clamp(watershedMaxSavedChunks, 256, 32768);
        wildlifePulseIntervalTicks = clamp(wildlifePulseIntervalTicks, 100, 2400);
        maxNearbyFish = clamp(maxNearbyFish, 0, 24);
        maxNearbyHerons = clamp(maxNearbyHerons, 0, 4);
        waterVoleLocalPopulationCap = clamp(waterVoleLocalPopulationCap, 0, 12);
        wildlifeSoundVolume = clamp(wildlifeSoundVolume, 0, 2);
        fisheryCrewSoundVolume = clamp(fisheryCrewSoundVolume, 0, 2);
        fisherySkiffSoundVolume = clamp(fisherySkiffSoundVolume, 0, 2);
        heronEggHatchTicks = clamp(heronEggHatchTicks, 200, 72000);
        heronChickGrowthTicks = clamp(heronChickGrowthTicks, 400, 144000);
        maxNearbyNestingHerons = clamp(maxNearbyNestingHerons, 2, 16);
        restorationHoldTicks = clamp(restorationHoldTicks, 200, 72000);
        restorationRange = clamp(restorationRange, 50, 300);
        restorationColumnsPerTick = clamp(restorationColumnsPerTick, 16, 256);
        restorationRescanTicks = clamp(restorationRescanTicks, 100, 2400);
        beaverMinimumRiverQuality = clamp(beaverMinimumRiverQuality, 1, 100);
        beaverQualityRange = clamp(beaverQualityRange, 16, 64);
        beaverConditionColumnsPerTick = clamp(beaverConditionColumnsPerTick, 32, 256);
        beaverLocalPopulationCap = clamp(beaverLocalPopulationCap, 2, 24);
        beaverSiteCandidates = clamp(beaverSiteCandidates, 24, 128);
        aiPathfindingBudgetPerWorldTick = clamp(aiPathfindingBudgetPerWorldTick, 1, 128);
        deliveryMaxLoadedChunks = clamp(deliveryMaxLoadedChunks, 0, 1024);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : min;
    }
}
