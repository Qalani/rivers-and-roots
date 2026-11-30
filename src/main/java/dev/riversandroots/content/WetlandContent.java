package dev.riversandroots.content;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.item.*;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;

public final class WetlandContent {
    private static AbstractBlock.Settings plant() {
        return AbstractBlock.Settings.create()
                .mapColor(MapColor.DARK_GREEN)
                .noCollision()
                .nonOpaque()
                .ticksRandomly()
                .strength(0)
                .sounds(BlockSoundGroup.WET_GRASS)
                .burnable()
                .pistonBehavior(PistonBehavior.DESTROY);
    }

    private static AbstractBlock.Settings thatch() {
        return AbstractBlock.Settings.create()
                .mapColor(MapColor.PALE_YELLOW)
                .strength(.5F)
                .sounds(BlockSoundGroup.GRASS)
                .burnable();
    }

    public static final WetlandPlantBlock RUSHES = new WetlandPlantBlock(plant());
    public static final WetlandPlantBlock MARSH_IRIS = new WetlandPlantBlock(plant());
    public static final Block THATCH = new Block(thatch());
    public static final StairsBlock THATCH_STAIRS = new StairsBlock(THATCH.getDefaultState(), thatch());
    public static final SlabBlock THATCH_SLAB = new SlabBlock(thatch());
    public static final CarpetBlock WOVEN_REED_MAT = new CarpetBlock(thatch());
    public static final WickerBasketBlock WICKER_BASKET = new WickerBasketBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.OAK_TAN)
            .strength(.7F)
            .sounds(BlockSoundGroup.WOOD)
            .nonOpaque()
            .burnable());
    public static final RiverStewardPlaqueBlock RIVER_STEWARD_PLAQUE =
            new RiverStewardPlaqueBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.GOLD)
                    .strength(1)
                    .sounds(BlockSoundGroup.WOOD)
                    .nonOpaque());
    public static BlockEntityType<WickerBasketBlockEntity> WICKER_BASKET_ENTITY;

    private WetlandContent() {}

    public static void register() {
        register("rushes", RUSHES);
        register("marsh_iris", MARSH_IRIS);
        register("thatch", THATCH);
        register("thatch_stairs", THATCH_STAIRS);
        register("thatch_slab", THATCH_SLAB);
        register("woven_reed_mat", WOVEN_REED_MAT);
        register("wicker_basket", WICKER_BASKET);
        register("river_steward_plaque", RIVER_STEWARD_PLAQUE);
        WICKER_BASKET_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("wicker_basket"),
                FabricBlockEntityTypeBuilder.create(WickerBasketBlockEntity::new, WICKER_BASKET)
                        .build());
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.NATURAL).register(e -> {
            e.add(RUSHES);
            e.add(MARSH_IRIS);
        });
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.BUILDING_BLOCKS).register(e -> {
            e.add(THATCH);
            e.add(THATCH_STAIRS);
            e.add(THATCH_SLAB);
            e.add(WOVEN_REED_MAT);
        });
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(e -> {
            e.add(WICKER_BASKET);
            e.add(RIVER_STEWARD_PLAQUE);
        });
        ComposterBlock.ITEM_TO_LEVEL_INCREASE_CHANCE.put(RUSHES.asItem(), .65F);
        ComposterBlock.ITEM_TO_LEVEL_INCREASE_CHANCE.put(MARSH_IRIS.asItem(), .65F);
        for (Block block : new Block[] {THATCH, THATCH_STAIRS, THATCH_SLAB, WOVEN_REED_MAT, WICKER_BASKET})
            FlammableBlockRegistry.getDefaultInstance().add(block, 30, 60);
        WetlandWorldGeneration.register();
    }

    private static void register(String name, Block block) {
        Registry.register(Registries.BLOCK, RiversAndRoots.id(name), block);
        Registry.register(Registries.ITEM, RiversAndRoots.id(name), new BlockItem(block, new Item.Settings()));
    }
}
