package dev.riversandroots.beaver.engineering;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

/** Structural blocks shared by colony engineering, world generation and the survey. */
public final class BeaverStructures {
    public static final BeaverDamBlock DAM = new BeaverDamBlock(
            AbstractBlock.Settings.copy(Blocks.OAK_PLANKS).strength(2.5F).nonOpaque());
    public static final BeaverLodgeBlock LODGE = new BeaverLodgeBlock(AbstractBlock.Settings.copy(Blocks.OAK_PLANKS)
            .strength(3F)
            .nonOpaque()
            .pistonBehavior(net.minecraft.block.piston.PistonBehavior.BLOCK));
    public static final BeaverDamOpeningBlock DAM_OPENING = new BeaverDamOpeningBlock(
            AbstractBlock.Settings.copy(Blocks.OAK_PLANKS).strength(2.5F).nonOpaque());
    public static final BeaverReinforcedMudBlock REINFORCED_MUD = new BeaverReinforcedMudBlock(
            AbstractBlock.Settings.copy(Blocks.MUD).strength(1F).nonOpaque());
    public static final BeaverAccessRampBlock ACCESS_RAMP = new BeaverAccessRampBlock(
            AbstractBlock.Settings.copy(Blocks.MUD).strength(1F).nonOpaque());
    public static final BeaverStockpileBlock STOCKPILE = new BeaverStockpileBlock(
            AbstractBlock.Settings.copy(Blocks.OAK_PLANKS).strength(2F).nonOpaque());
    public static BlockEntityType<BeaverStockpileBlockEntity> STOCKPILE_ENTITY;
    public static final BeaverPoolWaterBlock POND_WATER =
            new BeaverPoolWaterBlock(AbstractBlock.Settings.copy(Blocks.WATER)
                    .noCollision()
                    .nonOpaque()
                    .replaceable()
                    .dropsNothing());
    public static final Item POOL_WATER_BUCKET = new BeaverPoolWaterBucketItem(new Item.Settings().maxCount(1));
    private static boolean registered;

    private BeaverStructures() {}

    public static void register() {
        if (registered) return;
        registered = true;
        register("beaver_dam", DAM, true);
        register("beaver_lodge", LODGE, true);
        BeaverLodgeBlock.registerMigration();
        register("beaver_dam_opening", DAM_OPENING, true);
        register("beaver_reinforced_mud", REINFORCED_MUD, true);
        register("beaver_access_ramp", ACCESS_RAMP, true);
        register("beaver_stockpile", STOCKPILE, true);
        STOCKPILE_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("beaver_stockpile"),
                FabricBlockEntityTypeBuilder.create(BeaverStockpileBlockEntity::new, STOCKPILE)
                        .build());
        register("beaver_pool_water", POND_WATER, false);
        Registry.register(Registries.ITEM, RiversAndRoots.id("beaver_pool_water_bucket"), POOL_WATER_BUCKET);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(e -> e.add(STOCKPILE));
        BeaverMudSeams.register();
    }

    private static void register(String name, Block block, boolean item) {
        Registry.register(Registries.BLOCK, RiversAndRoots.id(name), block);
        if (item)
            Registry.register(Registries.ITEM, RiversAndRoots.id(name), new BlockItem(block, new Item.Settings()));
    }
}
