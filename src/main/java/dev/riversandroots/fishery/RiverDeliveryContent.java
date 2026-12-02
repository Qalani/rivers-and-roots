package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Small physical river logistics; neither registration nor a landing creates free workers or hulls. */
public final class RiverDeliveryContent {
    public static final RiverDeliveryLandingBlock LANDING =
            new RiverDeliveryLandingBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.SPRUCE_BROWN)
                    .strength(2.5F, 6)
                    .sounds(BlockSoundGroup.WOOD)
                    .nonOpaque());
    /** The overland stop: a timber loading deck on open ground, sharing the landing's block entity. */
    public static final WagonDepotBlock DEPOT = new WagonDepotBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.SPRUCE_BROWN)
            .strength(2.5F, 6)
            .sounds(BlockSoundGroup.WOOD)
            .nonOpaque());

    public static final HitchingPostBlock HITCHING_POST = new HitchingPostBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.SPRUCE_BROWN)
            .strength(2.5F, 6)
            .sounds(BlockSoundGroup.WOOD)
            .nonOpaque());
    public static final RiverWaybillItem WAYBILL = new RiverWaybillItem(new Item.Settings().maxCount(1));
    public static final TransportHubBlock HUB = new TransportHubBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.SPRUCE_BROWN)
            .strength(2.5F, 6)
            .sounds(BlockSoundGroup.WOOD)
            .nonOpaque());
    public static BlockEntityType<TransportHubBlockEntity> HUB_ENTITY;
    public static BlockEntityType<RiverDeliveryLandingBlockEntity> LANDING_ENTITY;
    public static ScreenHandlerType<RiverDeliveryScreenHandler> SCREEN_HANDLER;

    private RiverDeliveryContent() {}

    public static void register() {
        Registry.register(Registries.BLOCK, RiversAndRoots.id("delivery_landing"), LANDING);
        Registry.register(
                Registries.ITEM, RiversAndRoots.id("delivery_landing"), new BlockItem(LANDING, new Item.Settings()) {
                    @Override
                    public void appendTooltip(
                            net.minecraft.item.ItemStack stack,
                            TooltipContext context,
                            java.util.List<net.minecraft.text.Text> tooltip,
                            net.minecraft.item.tooltip.TooltipType type) {
                        tooltip.add(net.minecraft.text.Text.translatable(
                                        "block.riversandroots.delivery_landing.orientation_hint")
                                .formatted(net.minecraft.util.Formatting.GOLD));
                        tooltip.add(
                                net.minecraft.text.Text.translatable("block.riversandroots.delivery_landing.crew_hint")
                                        .formatted(net.minecraft.util.Formatting.GRAY));
                        tooltip.add(net.minecraft.text.Text.translatable(
                                        "block.riversandroots.delivery_landing.filter_hint")
                                .formatted(net.minecraft.util.Formatting.GRAY));
                        tooltip.add(
                                net.minecraft.text.Text.translatable("block.riversandroots.delivery_landing.route_hint")
                                        .formatted(net.minecraft.util.Formatting.GRAY));
                    }
                });
        Registry.register(Registries.BLOCK, RiversAndRoots.id("wagon_depot"), DEPOT);
        Registry.register(Registries.ITEM, RiversAndRoots.id("wagon_depot"), hinted(DEPOT, "wagon_depot", 4));
        Registry.register(Registries.BLOCK, RiversAndRoots.id("hitching_post"), HITCHING_POST);
        Registry.register(
                Registries.ITEM, RiversAndRoots.id("hitching_post"), hinted(HITCHING_POST, "hitching_post", 1));
        Registry.register(Registries.ITEM, RiversAndRoots.id("river_waybill"), WAYBILL);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("transport_hub"), HUB);
        Registry.register(Registries.ITEM, RiversAndRoots.id("transport_hub"), new BlockItem(HUB, new Item.Settings()) {
            @Override
            public void appendTooltip(
                    net.minecraft.item.ItemStack stack,
                    TooltipContext context,
                    java.util.List<net.minecraft.text.Text> tooltip,
                    net.minecraft.item.tooltip.TooltipType type) {
                tooltip.add(net.minecraft.text.Text.translatable("block.riversandroots.transport_hub.planning_hint")
                        .formatted(net.minecraft.util.Formatting.GRAY));
            }
        });
        HUB_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("transport_hub"),
                FabricBlockEntityTypeBuilder.create(TransportHubBlockEntity::new, HUB)
                        .build());
        LANDING_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("delivery_landing"),
                FabricBlockEntityTypeBuilder.create(RiverDeliveryLandingBlockEntity::new, LANDING, DEPOT)
                        .build());
        SCREEN_HANDLER = Registry.register(
                Registries.SCREEN_HANDLER,
                RiversAndRoots.id("river_delivery"),
                new ScreenHandlerType<>(RiverDeliveryScreenHandler::new, FeatureFlags.VANILLA_FEATURES));
    }

    /** A block item whose tooltip lists numbered hint lines, {@code block.riversandroots.<id>.hint_<n>}. */
    private static BlockItem hinted(net.minecraft.block.Block block, String id, int lines) {
        return new BlockItem(block, new Item.Settings()) {
            @Override
            public void appendTooltip(
                    net.minecraft.item.ItemStack stack,
                    TooltipContext context,
                    java.util.List<net.minecraft.text.Text> tooltip,
                    net.minecraft.item.tooltip.TooltipType type) {
                for (int line = 1; line <= lines; line++)
                    tooltip.add(net.minecraft.text.Text.translatable("block.riversandroots." + id + ".hint_" + line)
                            .formatted(
                                    line == 1
                                            ? net.minecraft.util.Formatting.GOLD
                                            : net.minecraft.util.Formatting.GRAY));
            }
        };
    }

    public static ActionResult installCrew(World world, BlockPos pos, PlayerEntity player, Hand hand) {
        if (!(world.getBlockEntity(pos) instanceof RiverDeliveryLandingBlockEntity landing)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        return landing.installCrew(player, hand) ? ActionResult.CONSUME : ActionResult.FAIL;
    }

    public static ActionResult useWaybillOnSkiff(PlayerEntity player, Hand hand, FisherySkiffEntity skiff) {
        return WAYBILL.useOnSkiff(player, hand, skiff);
    }
}
