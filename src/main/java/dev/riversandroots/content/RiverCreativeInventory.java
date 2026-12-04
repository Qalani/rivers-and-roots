package dev.riversandroots.content;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogBlock;
import dev.riversandroots.beaver.GnawedLogItem;
import dev.riversandroots.beaver.engineering.BeaverStructures;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.text.Text;

/** One complete discoverable catalogue, rebuilt from registered current content. */
public final class RiverCreativeInventory {
    public static final RegistryKey<ItemGroup> GROUP =
            RegistryKey.of(RegistryKeys.ITEM_GROUP, RiversAndRoots.id("rivers_and_roots"));
    private static final List<String> BLOCK_ORDER = List.of(
            "reed_bed",
            "rushes",
            "marsh_iris",
            "heron_nest",
            "thatch",
            "thatch_stairs",
            "thatch_slab",
            "woven_reed_mat",
            "wicker_basket",
            "river_steward_plaque",
            "river_survey_table",
            "riffle_gravel",
            "brushwood_bundle",
            "beaver_forage_cache",
            "gnawed_log",
            "beaver_stockpile",
            "beaver_reinforced_mud",
            "beaver_access_ramp",
            "beaver_dam",
            "beaver_dam_opening",
            "beaver_lodge",
            "beaver_pool_water",
            "sustainable_fishery",
            "fishery_landing",
            "fishery_dock",
            "fishery_scanner",
            "fishery_catch_store",
            "riverkeeper_boardwalk",
            "riverkeeper_boardwalk_steps",
            "riverkeeper_footbridge",
            "riverkeeper_railing",
            "riverkeeper_viewing_hide",
            "riverkeeper_marker_sign",
            "riverkeeper_habitat_basket",
            "riverkeeper_lantern",
            "water_vole_burrow");
    private static boolean registered;

    private RiverCreativeInventory() {}

    public static void register() {
        if (registered) return;
        registered = true;
        Registry.register(
                Registries.ITEM_GROUP,
                GROUP,
                FabricItemGroup.builder()
                        .displayName(Text.translatable("itemGroup.riversandroots.rivers_and_roots"))
                        .icon(() -> new ItemStack(RestorationContent.RIVER_SURVEY_TABLE))
                        .entries((context, entries) -> {
                            for (Item item : currentItems()) {
                                if (item == BeaverContent.GNAWED_LOG_ITEM) {
                                    for (var wood : GnawedLogBlock.Wood.values())
                                        for (int stage = 1; stage <= 4; stage++)
                                            entries.add(GnawedLogItem.variant(wood, stage));
                                } else entries.add(item);
                            }
                        })
                        .build());
    }

    public static boolean currentItem(Item item) {
        return item != Items.AIR
                && RiversAndRoots.MOD_ID.equals(Registries.ITEM.getId(item).getNamespace())
                && item != RestorationContent.REED_PLANTER
                && item != RestorationContent.WATERSHED_STAFF
                && !java.util.Set.of(
                                "sustainable_fishery_2",
                                "sustainable_fishery_3",
                                "sustainable_fishery_4",
                                "river_waybill",
                                "riverkeeper_boardwalk_corner")
                        .contains(Registries.ITEM.getId(item).getPath());
    }

    public static List<Item> currentItems() {
        return Registries.ITEM.stream()
                .filter(RiverCreativeInventory::currentItem)
                .sorted(Comparator.comparingInt(RiverCreativeInventory::rank)
                        .thenComparing(item -> Registries.ITEM.getId(item).getPath()))
                .toList();
    }

    /** Fluids are represented by a real placing bucket, just as vanilla water is. */
    public static Item itemFor(Block block) {
        if (block instanceof dev.riversandroots.fishery.SustainableFisheryBlock)
            return dev.riversandroots.fishery.FisheryContent.FISHERIES
                    .getFirst()
                    .asItem();
        return block == BeaverStructures.POND_WATER ? BeaverStructures.POOL_WATER_BUCKET : block.asItem();
    }

    private static int rank(Item item) {
        String blockName = item == BeaverStructures.POOL_WATER_BUCKET
                ? "beaver_pool_water"
                : item instanceof BlockItem block
                        ? Registries.BLOCK.getId(block.getBlock()).getPath()
                        : "";
        int rank = BLOCK_ORDER.indexOf(blockName);
        return rank < 0 ? 100 : rank;
    }
}
