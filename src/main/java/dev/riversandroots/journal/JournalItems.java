package dev.riversandroots.journal;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

public final class JournalItems {
    public static final Item FIELD_JOURNAL = new FieldJournalItem(new Item.Settings().maxCount(1));
    public static final Item SURVEY_STAFF = new SurveyStaffItem(new Item.Settings().maxCount(1));

    private JournalItems() {}

    public static void register() {
        Registry.register(Registries.ITEM, RiversAndRoots.id("field_journal"), FIELD_JOURNAL);
        Registry.register(Registries.ITEM, RiversAndRoots.id("survey_staff"), SURVEY_STAFF);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> {
            entries.add(FIELD_JOURNAL);
            entries.add(SURVEY_STAFF);
        });
    }

    private static final class FieldJournalItem extends Item {
        FieldJournalItem(Settings settings) {
            super(settings);
        }

        @Override
        public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
            if (user instanceof ServerPlayerEntity player) RiverJournal.openJournal(player);
            return TypedActionResult.success(user.getStackInHand(hand), world.isClient);
        }

        @Override
        public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
            tooltip.add(
                    Text.translatable("item.riversandroots.field_journal.tip").formatted(Formatting.GRAY));
        }
    }

    private static final class SurveyStaffItem extends Item {
        SurveyStaffItem(Settings settings) {
            super(settings);
        }

        @Override
        public ActionResult useOnBlock(ItemUsageContext context) {
            if (context.getPlayer() instanceof ServerPlayerEntity player) {
                RiverJournal.survey(player, context.getBlockPos(), player.isSneaking());
            }
            return ActionResult.success(context.getWorld().isClient);
        }

        @Override
        public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
            if (user instanceof ServerPlayerEntity player) {
                var hit = raycast(world, user, RaycastContext.FluidHandling.SOURCE_ONLY);
                RiverJournal.survey(
                        player,
                        hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : player.getBlockPos(),
                        player.isSneaking());
            }
            return TypedActionResult.success(user.getStackInHand(hand), world.isClient);
        }

        @Override
        public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
            tooltip.add(
                    Text.translatable("item.riversandroots.survey_staff.tip").formatted(Formatting.GRAY));
            tooltip.add(Text.translatable("item.riversandroots.survey_staff.sneak_tip")
                    .formatted(Formatting.AQUA));
        }
    }
}
