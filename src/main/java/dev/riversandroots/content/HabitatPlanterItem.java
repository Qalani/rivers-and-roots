package dev.riversandroots.content;

import dev.riversandroots.block.ModBlocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** A bounded planting aid: all placed plants and bone meal come from the off hand. */
public final class HabitatPlanterItem extends Item {
    private final boolean watershed;
    private final List<BlockPos> offsets;

    public HabitatPlanterItem(boolean watershed, Settings settings) {
        super(settings.maxDamage(watershed ? 1024 : 256));
        this.watershed = watershed;
        int radius = watershed ? 2 : 1;
        var points = new ArrayList<BlockPos>();
        for (int x = -radius; x <= radius; x++)
            for (int z = -radius; z <= radius; z++) points.add(new BlockPos(x, 0, z));
        points.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(BlockPos.ORIGIN)));
        offsets = List.copyOf(points);
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        PlayerEntity player = context.getPlayer();
        if (player == null || context.getHand() != Hand.MAIN_HAND) return ActionResult.PASS;
        if (player.isSpectator() || !player.canModifyBlocks()) return ActionResult.FAIL;
        ItemStack tool = context.getStack(), supplies = player.getOffHandStack();
        boolean tending = watershed && supplies.isOf(Items.BONE_MEAL);
        if (!tending && !supports(supplies)) {
            if (!context.getWorld().isClient)
                player.sendMessage(
                        Text.translatable(
                                watershed
                                        ? "item.riversandroots.watershed_staff.supplies"
                                        : "item.riversandroots.reed_planter.supplies"),
                        true);
            return ActionResult.FAIL;
        }
        if (context.getWorld().isClient) return ActionResult.SUCCESS;
        if (!(context.getWorld() instanceof ServerWorld world)
                || player.getItemCooldownManager().isCoolingDown(this)) return ActionResult.FAIL;

        int successful = 0;
        for (BlockPos offset : offsets) {
            if (tool.isEmpty()
                    || supplies.isEmpty()
                    || player.getMainHandStack() != tool
                    || player.getOffHandStack() != supplies) break;
            BlockPos clicked = context.getBlockPos().add(offset);
            if (!neighboursLoaded(world, clicked)) continue;
            BlockHitResult hit =
                    new BlockHitResult(Vec3d.ofCenter(clicked).add(0, .5, 0), Direction.UP, clicked, false);
            ItemUsageContext use = new ItemUsageContext(player, Hand.OFF_HAND, hit);
            BlockPos target = tending ? clicked : new ItemPlacementContext(use).getBlockPos();
            if (!permitted(world, player, clicked)
                    || !permitted(world, player, target)
                    || !permitted(world, player, target.up())
                    || !visible(world, player, target)) continue;

            if (tending) {
                // These two plants propagate only themselves, with no remote
                // tree growth or broad vanilla underwater bonemeal scatter.
                Block block = world.getBlockState(target).getBlock();
                if (block != WetlandContent.RUSHES && block != WetlandContent.MARSH_IRIS) continue;
            } else {
                BlockState existing = world.getBlockState(target);
                // Fill cleared spaces; do not replace another planted habitat.
                if (!(existing.isAir() || existing.isOf(Blocks.WATER))) continue;
            }

            // Respect per-position protection callbacks as a normal off-hand
            // use, then let the actual supplied item perform its own placement,
            // survival/space checks, consumption, drops and block notifications.
            if (UseBlockCallback.EVENT.invoker().interact(player, world, Hand.OFF_HAND, hit) != ActionResult.PASS)
                continue;
            if (player.getMainHandStack() != tool || player.getOffHandStack() != supplies || supplies.isEmpty()) break;
            int count = supplies.getCount();
            ActionResult used = supplies.useOnBlock(use);
            if (player.isCreative()) supplies.setCount(count);
            if (used.isAccepted()) {
                successful++;
                tool.damage(1, player, LivingEntity.getSlotForHand(Hand.MAIN_HAND));
            }
        }
        player.getItemCooldownManager().set(this, successful == 0 ? 5 : watershed ? 20 : 10);
        player.sendMessage(
                Text.translatable(
                        successful == 0
                                ? "item.riversandroots.planter.no_space"
                                : tending
                                        ? "item.riversandroots.planter.tended"
                                        : "item.riversandroots.planter.planted",
                        successful),
                true);
        return successful > 0 ? ActionResult.CONSUME : ActionResult.FAIL;
    }

    private boolean supports(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) return false;
        Block block = item.getBlock();
        return block == ModBlocks.REED_BED
                || block == WetlandContent.RUSHES
                || block == WetlandContent.MARSH_IRIS
                || block == Blocks.SUGAR_CANE
                || block == Blocks.SEAGRASS
                || watershed
                        && (block.getDefaultState().isIn(BlockTags.FLOWERS)
                                || block.getDefaultState().isIn(BlockTags.SAPLINGS));
    }

    private static boolean neighboursLoaded(ServerWorld world, BlockPos pos) {
        return world.isChunkLoaded(pos.add(-1, 0, -1)) && world.isChunkLoaded(pos.add(1, 0, 1));
    }

    private static boolean permitted(ServerWorld world, PlayerEntity player, BlockPos pos) {
        return world.isInBuildLimit(pos)
                && neighboursLoaded(world, pos)
                && world.canPlayerModifyAt(player, pos)
                && player.canInteractWithBlockAt(pos, 0);
    }

    private static boolean visible(ServerWorld world, PlayerEntity player, BlockPos pos) {
        BlockHitResult sight = world.raycast(new RaycastContext(
                player.getEyePos(),
                Vec3d.ofCenter(pos),
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                player));
        return sight.getType() == HitResult.Type.MISS || sight.getBlockPos().equals(pos);
    }

    @Override
    public boolean canRepair(ItemStack stack, ItemStack ingredient) {
        return ingredient.isOf(watershed ? Items.AMETHYST_SHARD : Items.BAMBOO) || super.canRepair(stack, ingredient);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable(
                        watershed ? "item.riversandroots.watershed_staff.tip" : "item.riversandroots.reed_planter.tip")
                .formatted(Formatting.GRAY));
        tooltip.add(Text.translatable(
                        watershed
                                ? "item.riversandroots.watershed_staff.tend_tip"
                                : "item.riversandroots.reed_planter.repair_tip")
                .formatted(Formatting.GRAY));
        if (watershed)
            tooltip.add(Text.translatable("item.riversandroots.watershed_staff.repair_tip")
                    .formatted(Formatting.GRAY));
    }
}
