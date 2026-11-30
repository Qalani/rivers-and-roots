package dev.riversandroots.fishery;

import java.util.List;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;

/** Retained identifier for old saved stacks; route planning now belongs to the hub. */
public final class RiverWaybillItem extends Item {
    public RiverWaybillItem(Settings settings) {
        super(settings);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.riversandroots.river_waybill.route_hint")
                .formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.river_waybill.reset_hint")
                .formatted(Formatting.GRAY));
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        var player = context.getPlayer();
        if (player != null
                && player.isSneaking()
                && context.getWorld().getBlockState(context.getBlockPos()).isOf(RiverDeliveryContent.HUB))
            return TransportHubBlock.recoverWaybill(
                            context.getStack(), context.getWorld(), context.getBlockPos(), player)
                    ? ActionResult.success(context.getWorld().isClient)
                    : ActionResult.FAIL;
        if (context.getPlayer() != null && !context.getWorld().isClient)
            context.getPlayer()
                    .sendMessage(
                            Text.literal(
                                    "Use a Transport Hub to plan routes. Sneak-use the hub with this old waybill to recover its paper and string."),
                            true);
        return ActionResult.success(context.getWorld().isClient);
    }

    public ActionResult useOnSkiff(PlayerEntity player, Hand hand, FisherySkiffEntity skiff) {
        if (!player.getWorld().isClient)
            player.sendMessage(Text.literal("Assign transport skiffs in the Transport Hub's Fleet view."), true);
        return ActionResult.success(player.getWorld().isClient);
    }
}
