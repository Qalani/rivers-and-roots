package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** The Carrier's Hut: Coglings walking cargo between nearby fisheries and Wagon Depots. */
public final class CarrierContent {
    public static final CarrierHutBlock HUT = new CarrierHutBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.SPRUCE_BROWN)
            .strength(2.5F, 6)
            .sounds(BlockSoundGroup.WOOD)
            .nonOpaque());
    public static BlockEntityType<CarrierHutBlockEntity> HUT_ENTITY;
    public static ExtendedScreenHandlerType<CarrierHutScreenHandler, CarrierHutScreenHandler.Opening> SCREEN_HANDLER;

    private CarrierContent() {}

    public static void register() {
        Registry.register(Registries.BLOCK, RiversAndRoots.id("carrier_hut"), HUT);
        Registry.register(Registries.ITEM, RiversAndRoots.id("carrier_hut"), new BlockItem(HUT, new Item.Settings()) {
            @Override
            public void appendTooltip(
                    ItemStack stack, TooltipContext context, java.util.List<Text> tooltip, TooltipType type) {
                for (int line = 1; line <= 4; line++)
                    tooltip.add(Text.translatable("block.riversandroots.carrier_hut.hint_" + line)
                            .formatted(line == 1 ? Formatting.GOLD : Formatting.GRAY));
            }
        });
        HUT_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("carrier_hut"),
                FabricBlockEntityTypeBuilder.create(CarrierHutBlockEntity::new, HUT)
                        .build());
        SCREEN_HANDLER = Registry.register(
                Registries.SCREEN_HANDLER,
                RiversAndRoots.id("carrier_hut"),
                new ExtendedScreenHandlerType<>(CarrierHutScreenHandler::new, CarrierHutScreenHandler.Opening.CODEC));
    }
}
