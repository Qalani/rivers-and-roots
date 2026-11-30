package dev.riversandroots.beaver;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnLocationTypes;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Rarity;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.BiomeKeys;

/** Beaver wildlife, finite gnawing and save-safe timber felling. */
public final class BeaverContent {
    public static final GnawedLogBlock GNAWED_LOG = new GnawedLogBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.OAK_TAN)
            .strength(2)
            .sounds(BlockSoundGroup.WOOD)
            .burnable());
    public static final Item GNAWED_LOG_ITEM = new GnawedLogItem(new Item.Settings());
    public static final BeaverForageBlock FORAGE_CACHE = new BeaverForageBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.BROWN)
            .strength(.4f)
            .sounds(BlockSoundGroup.GRASS)
            .nonOpaque());
    public static final Item FORAGE_BUNDLE =
            new BlockItem(FORAGE_CACHE, new Item.Settings().maxCount(16).rarity(Rarity.UNCOMMON)) {
                @Override
                public String getTranslationKey() {
                    return "item.riversandroots.beaver_forage_bundle";
                }
            };
    public static final Item TOOTH_FRAGMENT = new Item(new Item.Settings());
    public static final Item TOOTH = new Item(new Item.Settings().rarity(Rarity.UNCOMMON));
    public static final EntityType<FallingTimberEntity> FALLING_TIMBER = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("falling_timber"),
            FabricEntityTypeBuilder.<FallingTimberEntity>create(SpawnGroup.MISC, FallingTimberEntity::new)
                    .dimensions(EntityDimensions.fixed(0, 0))
                    .trackRangeBlocks(96)
                    .trackedUpdateRate(1)
                    .build());
    public static final EntityType<BeaverEntity> BEAVER = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("beaver"),
            FabricEntityTypeBuilder.<BeaverEntity>createMob()
                    .spawnGroup(SpawnGroup.CREATURE)
                    .entityFactory(BeaverEntity::new)
                    .dimensions(EntityDimensions.changing(.8f, .65f).withEyeHeight(.48f))
                    .trackRangeBlocks(64)
                    .trackedUpdateRate(3)
                    .defaultAttributes(BeaverEntity::createAttributes)
                    .spawnRestriction(
                            SpawnLocationTypes.UNRESTRICTED,
                            Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                            BeaverEntity::canSpawn)
                    .build());
    public static final Item SPAWN_EGG = new SpawnEggItem(BEAVER, 0x68432F, 0xC69660, new Item.Settings());
    public static BlockEntityType<BeaverForageBlockEntity> FORAGE_ENTITY;

    private BeaverContent() {}

    public static void register() {
        Registry.register(Registries.BLOCK, RiversAndRoots.id("gnawed_log"), GNAWED_LOG);
        Registry.register(Registries.ITEM, RiversAndRoots.id("gnawed_log"), GNAWED_LOG_ITEM);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("beaver_forage_cache"), FORAGE_CACHE);
        Registry.register(Registries.ITEM, RiversAndRoots.id("beaver_forage_bundle"), FORAGE_BUNDLE);
        Registry.register(Registries.ITEM, RiversAndRoots.id("beaver_tooth_fragment"), TOOTH_FRAGMENT);
        Registry.register(Registries.ITEM, RiversAndRoots.id("beaver_tooth"), TOOTH);
        Registry.register(Registries.ITEM, RiversAndRoots.id("beaver_spawn_egg"), SPAWN_EGG);
        FORAGE_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("beaver_forage_cache"),
                FabricBlockEntityTypeBuilder.create(BeaverForageBlockEntity::new, FORAGE_CACHE)
                        .build());
        BeaverEngineering.register();
        BiomeModifications.addSpawn(
                BiomeSelectors.includeByKey(BiomeKeys.RIVER, BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP),
                SpawnGroup.CREATURE,
                BEAVER,
                3,
                1,
                2);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.SPAWN_EGGS).register(e -> e.add(SPAWN_EGG));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(e -> e.add(FORAGE_BUNDLE));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.INGREDIENTS).register(e -> {
            e.add(TOOTH_FRAGMENT);
            e.add(TOOTH);
        });
    }
}
