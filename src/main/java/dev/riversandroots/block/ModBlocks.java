package dev.riversandroots.block;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.ComposterBlock;
import net.minecraft.block.MapColor;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;

public final class ModBlocks {
    public static final ReedBedBlock REED_BED = new ReedBedBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.DARK_GREEN)
            .nonOpaque()
            .dynamicBounds()
            .ticksRandomly()
            .strength(0.2F)
            .sounds(BlockSoundGroup.WET_GRASS)
            .burnable()
            .pistonBehavior(PistonBehavior.DESTROY));
    public static final Item REED_BED_ITEM = new BlockItem(REED_BED, new Item.Settings());

    private ModBlocks() {}

    public static void register() {
        Registry.register(Registries.BLOCK, RiversAndRoots.id("reed_bed"), REED_BED);
        Registry.register(Registries.ITEM, RiversAndRoots.id("reed_bed"), REED_BED_ITEM);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.NATURAL).register(entries -> entries.add(REED_BED_ITEM));
        ComposterBlock.ITEM_TO_LEVEL_INCREASE_CHANCE.put(REED_BED_ITEM, 0.65F);
    }
}
