package dev.riversandroots.riverkeeper;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.type.WoodTypeBuilder;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SignItem;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** The small, attainable building collection sold by the River Survey Table. */
public final class RiverkeeperBuildings {
    public static final WoodType WOOD_TYPE =
            WoodTypeBuilder.copyOf(WoodType.OAK).register(RiversAndRoots.id("riverkeeper"), BlockSetType.OAK);
    public static final RiverkeeperBoardwalkBlock BOARDWALK =
            new RiverkeeperBoardwalkBlock(RiverkeeperBoardwalkBlock.Style.STRAIGHT, timber());
    /** Retired: kept only so old worlds load, and turned into {@link #BOARDWALK} as they do. */
    public static final RiverkeeperBoardwalkBlock BOARDWALK_CORNER =
            new RiverkeeperBoardwalkBlock(RiverkeeperBoardwalkBlock.Style.CORNER, timber());

    /** Retired with the corner block; carried, it turns into boardwalks. */
    public static final Item BOARDWALK_CORNER_ITEM = new LegacyBoardwalkCorner.CornerItem(new Item.Settings());

    public static final RiverkeeperBoardwalkBlock BOARDWALK_STEPS =
            new RiverkeeperBoardwalkBlock(RiverkeeperBoardwalkBlock.Style.STEPS, timber());
    public static final RiverkeeperFootbridgeBlock FOOTBRIDGE =
            new RiverkeeperFootbridgeBlock(timber().pistonBehavior(PistonBehavior.BLOCK));
    public static final RiverkeeperRailingBlock RAILING = new RiverkeeperRailingBlock(timber());
    /** Legs and arches the decks put up for themselves; no item, no drops. */
    public static final RiverkeeperDeckSupportBlock DECK_SUPPORT =
            new RiverkeeperDeckSupportBlock(timber().dropsNothing().pistonBehavior(PistonBehavior.BLOCK));

    public static final ViewingHideBlock VIEWING_HIDE =
            new ViewingHideBlock(timber().pistonBehavior(PistonBehavior.BLOCK));
    public static final SignBlock MARKER_SIGN = new SignBlock(WOOD_TYPE, AbstractBlock.Settings.copy(Blocks.OAK_SIGN));
    // Standing-sign settings avoid inheriting OAK_WALL_SIGN's explicit oak loot
    // redirect. The wall marker has its own table returning our marker-sign item.
    public static final WallSignBlock WALL_MARKER_SIGN =
            new WallSignBlock(WOOD_TYPE, AbstractBlock.Settings.copy(Blocks.OAK_SIGN));
    public static final SignItem MARKER_SIGN_ITEM =
            new SignItem(new Item.Settings().maxCount(16), MARKER_SIGN, WALL_MARKER_SIGN) {
                @Override
                public void appendTooltip(
                        ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
                    tooltip.add(Text.translatable("block.riversandroots.riverkeeper_marker_sign.tip")
                            .formatted(Formatting.GRAY));
                }
            };
    public static final RiverkeeperHabitatBasketBlock HABITAT_BASKET =
            new RiverkeeperHabitatBasketBlock(AbstractBlock.Settings.copy(Blocks.OAK_PLANKS)
                    .strength(.6F)
                    .nonOpaque()
                    .pistonBehavior(PistonBehavior.DESTROY));
    public static final LanternBlock LANTERN =
            new LanternBlock(AbstractBlock.Settings.copy(Blocks.LANTERN).luminance(state -> 12));
    private static boolean registered;

    private RiverkeeperBuildings() {}

    private static AbstractBlock.Settings timber() {
        return AbstractBlock.Settings.copy(Blocks.OAK_PLANKS)
                .strength(2F)
                .nonOpaque()
                .burnable();
    }

    public static void register() {
        if (registered) return;
        registered = true;
        Registry.register(Registries.BLOCK, RiversAndRoots.id("riverkeeper_boardwalk"), BOARDWALK);
        Registry.register(
                Registries.ITEM,
                RiversAndRoots.id("riverkeeper_boardwalk"),
                new BoardwalkItem(BOARDWALK, new Item.Settings()));
        Registry.register(Registries.BLOCK, RiversAndRoots.id("riverkeeper_boardwalk_corner"), BOARDWALK_CORNER);
        Registry.register(Registries.ITEM, RiversAndRoots.id("riverkeeper_boardwalk_corner"), BOARDWALK_CORNER_ITEM);
        LegacyBoardwalkCorner.register();
        registerBlockItem("riverkeeper_boardwalk_steps", BOARDWALK_STEPS);
        registerBlockItem("riverkeeper_footbridge", FOOTBRIDGE);
        registerBlockItem("riverkeeper_railing", RAILING);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("riverkeeper_deck_support"), DECK_SUPPORT);
        registerBlockItem("riverkeeper_viewing_hide", VIEWING_HIDE);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("riverkeeper_marker_sign"), MARKER_SIGN);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("riverkeeper_wall_marker_sign"), WALL_MARKER_SIGN);
        Registry.register(Registries.ITEM, RiversAndRoots.id("riverkeeper_marker_sign"), MARKER_SIGN_ITEM);
        BlockEntityType.SIGN.addSupportedBlock(MARKER_SIGN);
        BlockEntityType.SIGN.addSupportedBlock(WALL_MARKER_SIGN);
        registerBlockItem("riverkeeper_habitat_basket", HABITAT_BASKET);
        registerBlockItem("riverkeeper_lantern", LANTERN);
        for (Block block : List.of(
                BOARDWALK,
                BOARDWALK_CORNER,
                BOARDWALK_STEPS,
                FOOTBRIDGE,
                RAILING,
                DECK_SUPPORT,
                VIEWING_HIDE,
                MARKER_SIGN,
                WALL_MARKER_SIGN,
                HABITAT_BASKET)) FlammableBlockRegistry.getDefaultInstance().add(block, 5, 20);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(entries -> {
            entries.add(BOARDWALK);
            entries.add(BOARDWALK_STEPS);
            entries.add(FOOTBRIDGE);
            entries.add(RAILING);
            entries.add(VIEWING_HIDE);
            entries.add(MARKER_SIGN_ITEM);
            entries.add(HABITAT_BASKET);
            entries.add(LANTERN);
        });
        RiverkeeperStructureBlock.registerRecovery();
        DeckSupports.register();
    }

    private static void registerBlockItem(String name, Block block) {
        Registry.register(Registries.BLOCK, RiversAndRoots.id(name), block);
        Item item = block instanceof RiverkeeperStructureBlock structure
                ? new RiverkeeperStructureItem(structure, new Item.Settings())
                : new BlockItem(block, new Item.Settings()) {
                    @Override
                    public void appendTooltip(
                            ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
                        tooltip.add(Text.translatable(block.getTranslationKey() + ".tip")
                                .formatted(Formatting.GRAY));
                    }
                };
        Registry.register(Registries.ITEM, RiversAndRoots.id(name), item);
    }
}
