package dev.riversandroots.content;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import java.util.List;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Rarity;

/** Workstation and habitat materials for the connected-water restoration survey. */
public final class RestorationContent {
    public static final RiverSurveyTableBlock RIVER_SURVEY_TABLE =
            new RiverSurveyTableBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.OAK_TAN)
                    .strength(2.0F)
                    .sounds(BlockSoundGroup.WOOD)
                    .nonOpaque()
                    .burnable());
    // Compacted substrate stays where the player places it, including underwater.
    public static final Block RIFFLE_GRAVEL = new Block(AbstractBlock.Settings.create()
            .mapColor(MapColor.STONE_GRAY)
            .strength(.7F)
            .sounds(BlockSoundGroup.GRAVEL));
    public static final BrushwoodBundleBlock BRUSHWOOD_BUNDLE = new BrushwoodBundleBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.BROWN)
            .strength(.4F)
            .sounds(BlockSoundGroup.WOOD)
            .noCollision()
            .nonOpaque()
            .burnable());
    /** Hidden registry stubs preserve old saves; opening a table exchanges them for Marks. */
    public static final Item REED_PLANTER = new Item(new Item.Settings().maxDamage(256));

    public static final Item RIVERBED_SPADE = new RiverbedSpadeItem(new Item.Settings().rarity(Rarity.UNCOMMON));
    public static final Item WADERS = new MarshWadersItem(new Item.Settings().rarity(Rarity.RARE));
    public static final Item WATERSHED_STAFF = new Item(new Item.Settings().maxDamage(1024));
    public static final Item HOOD =
            new RiverkeeperArmorItem(ArmorItem.Type.HELMET, new Item.Settings().rarity(Rarity.UNCOMMON));
    public static final Item COAT =
            new RiverkeeperArmorItem(ArmorItem.Type.CHESTPLATE, new Item.Settings().rarity(Rarity.RARE));
    public static final Item TROUSERS =
            new RiverkeeperArmorItem(ArmorItem.Type.LEGGINGS, new Item.Settings().rarity(Rarity.UNCOMMON));
    public static BlockEntityType<RiverSurveyTableBlockEntity> SURVEY_TABLE_ENTITY;

    private RestorationContent() {}

    public static void register() {
        register("river_survey_table", RIVER_SURVEY_TABLE);
        register("riffle_gravel", RIFFLE_GRAVEL);
        register("brushwood_bundle", BRUSHWOOD_BUNDLE);
        Registry.register(Registries.ITEM, RiversAndRoots.id("reed_planter"), REED_PLANTER);
        Registry.register(Registries.ITEM, RiversAndRoots.id("riverbed_spade"), RIVERBED_SPADE);
        Registry.register(Registries.ITEM, RiversAndRoots.id("waders"), WADERS);
        Registry.register(Registries.ITEM, RiversAndRoots.id("watershed_staff"), WATERSHED_STAFF);
        Registry.register(Registries.ITEM, RiversAndRoots.id("riverkeeper_hood"), HOOD);
        Registry.register(Registries.ITEM, RiversAndRoots.id("riverkeeper_coat"), COAT);
        Registry.register(Registries.ITEM, RiversAndRoots.id("riverkeeper_trousers"), TROUSERS);
        SURVEY_TABLE_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("river_survey_table"),
                FabricBlockEntityTypeBuilder.create(RiverSurveyTableBlockEntity::new, RIVER_SURVEY_TABLE)
                        .build());
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(e -> e.add(RIVER_SURVEY_TABLE));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.NATURAL).register(e -> {
            e.add(RIFFLE_GRAVEL);
            e.add(BRUSHWOOD_BUNDLE);
        });
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(e -> {
            e.add(RIVERBED_SPADE);
        });
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.COMBAT).register(e -> {
            e.add(HOOD);
            e.add(COAT);
            e.add(TROUSERS);
            e.add(rewardStack(2, e.getContext().lookup()));
        });
        FlammableBlockRegistry.getDefaultInstance().add(RIVER_SURVEY_TABLE, 5, 20);
        FlammableBlockRegistry.getDefaultInstance().add(BRUSHWOOD_BUNDLE, 15, 40);
    }

    /** Tier ordinals are Small=0, Medium=1, Large=2, Huge=3. */
    public static ItemStack rewardStack(int tierOrdinal, ServerWorld world) {
        return rewardStack(tierOrdinal, world.getRegistryManager());
    }

    private static ItemStack rewardStack(int tierOrdinal, RegistryWrapper.WrapperLookup lookup) {
        Item item =
                switch (tierOrdinal) {
                    case 0 -> HOOD;
                    case 1 -> RIVERBED_SPADE;
                    case 2 -> WADERS;
                    case 3 -> COAT;
                    default -> throw new IllegalArgumentException("Unknown restoration reward tier " + tierOrdinal);
                };
        ItemStack stack = new ItemStack(item);
        if (tierOrdinal == 2)
            stack.addEnchantment(
                    lookup.getWrapperOrThrow(RegistryKeys.ENCHANTMENT).getOrThrow(Enchantments.DEPTH_STRIDER), 3);
        return stack;
    }

    private static void register(String name, Block block) {
        Registry.register(Registries.BLOCK, RiversAndRoots.id(name), block);
        Registry.register(Registries.ITEM, RiversAndRoots.id(name), new BlockItem(block, new Item.Settings()) {
            @Override
            public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
                tooltip.add(Text.translatable("block.riversandroots." + name + ".tip")
                        .formatted(Formatting.GRAY));
            }
        });
    }
}
