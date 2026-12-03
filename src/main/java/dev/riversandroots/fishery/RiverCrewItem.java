package dev.riversandroots.fishery;

import java.util.List;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;

/** A little crafted clockwork worker. Its item retains identity, never an owner's inventory. */
public final class RiverCrewItem extends Item {
    public RiverCrewItem(Settings settings) {
        super(settings);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(
                Text.translatable("item.riversandroots.river_crew.skiff_hint").formatted(Formatting.GRAY));
        tooltip.add(
                Text.translatable("item.riversandroots.river_crew.landing_hint").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.river_crew.identity_hint")
                .formatted(Formatting.GRAY));
    }

    public static NbtCompound identity(ItemStack stack) {
        NbtCompound result = new NbtCompound();
        NbtCompound data = stack.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT)
                .copyNbt();
        if (data.contains("RiverkeeperCrew", NbtElement.COMPOUND_TYPE))
            result.put("RiverkeeperCrew", data.getCompound("RiverkeeperCrew").copy());
        return result;
    }

    public static ItemStack createFor(Entity worker) {
        NbtCompound saved = new NbtCompound();
        worker.writeNbt(saved);
        NbtCompound identity = new NbtCompound();
        if (saved.contains("RiverkeeperCrew", NbtElement.COMPOUND_TYPE))
            identity.put("RiverkeeperCrew", saved.getCompound("RiverkeeperCrew").copy());
        ItemStack result = new ItemStack(FisheryContent.CREW_ITEM);
        result.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(identity));
        if (worker.hasCustomName()) result.set(DataComponentTypes.CUSTOM_NAME, worker.getCustomName());
        return result;
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        if (context.getPlayer() == null) return ActionResult.PASS;
        var world = context.getWorld();
        var pos = context.getBlockPos();
        if (!world.isChunkLoaded(pos) || !context.getPlayer().canModifyAt(world, pos)) return ActionResult.FAIL;
        if (world.getBlockEntity(pos) instanceof SustainableFisheryBlockEntity station) {
            if (!world.isClient && !station.installCrew(context.getPlayer(), context.getHand()))
                return ActionResult.FAIL;
            return ActionResult.success(world.isClient);
        }
        if (world.getBlockEntity(pos) instanceof CarrierHutBlockEntity hut) {
            if (!world.isClient && !hut.installCrew(context.getPlayer(), context.getHand())) return ActionResult.FAIL;
            return ActionResult.success(world.isClient);
        }
        return RiverDeliveryContent.installCrew(world, pos, context.getPlayer(), context.getHand());
    }
}
