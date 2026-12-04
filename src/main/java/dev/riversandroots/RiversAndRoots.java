package dev.riversandroots;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.content.RiverCreativeInventory;
import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.journal.JournalItems;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.nesting.Nesting;
import dev.riversandroots.network.RiverNetworking;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedSettings;
import dev.riversandroots.worldgen.ModWorldGeneration;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.ItemGroups;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class RiversAndRoots implements ModInitializer {
    public static final String MOD_ID = "riversandroots";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static ModConfig CONFIG;

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        CONFIG = ModConfig.load();
        dev.riversandroots.sound.RiverSounds.register();
        dev.riversandroots.performance.AiPerformance.register();
        ModBlocks.register();
        WetlandContent.register();
        RestorationContent.register();
        Nesting.register();
        ModEntities.register();
        BeaverContent.register();
        dev.riversandroots.fishery.FisheryContent.register();
        dev.riversandroots.fishery.RiverDeliveryContent.register();
        dev.riversandroots.fishery.CarrierContent.register();
        dev.riversandroots.fishery.PathWear.register();
        dev.riversandroots.fishery.TransportSkiffModules.register();
        dev.riversandroots.fishery.DeliveryUpgrades.register();
        dev.riversandroots.fishery.DeliveryChunkLoader.register();
        dev.riversandroots.riverkeeper.RiverkeeperBuildings.register();
        dev.riversandroots.riverkeeper.RiverkeeperPennants.register();
        dev.riversandroots.vole.WaterVoleContent.register();
        JournalItems.register();
        RiverCreativeInventory.register();
        RiverNetworking.register();
        dev.riversandroots.fishery.TransportHubManager.register();
        RestorationManager.register();
        ModWorldGeneration.register();
        WatershedManager.configure(new WatershedSettings(
                CONFIG.watershedColumnsPerTick,
                CONFIG.watershedRescanIntervalTicks,
                CONFIG.watershedPlayerChunkRadius,
                CONFIG.watershedMaxQueuedChunks,
                CONFIG.watershedMaxSavedChunks));
        WatershedManager.register();
        RiverWildlife.register();
        RiverJournal.register();
        RiverCommands.register();
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.SPAWN_EGGS).register(entries -> {
            entries.add(ModEntities.HERON_SPAWN_EGG);
            entries.add(ModEntities.WHITE_TAILED_EAGLE_SPAWN_EGG);
        });
        LOGGER.info(
                "Rivers and Roots {} initialised",
                FabricLoader.getInstance()
                        .getModContainer(MOD_ID)
                        .map(mod -> mod.getMetadata().getVersion().getFriendlyString())
                        .orElse("(unknown version)"));
    }
}
