package dev.riversandroots.beaver.engineering;

import java.util.List;
import net.minecraft.advancement.criterion.Criteria;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidFillable;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Creative access to the actual bounded pool block, without assigning a colony's ownership. */
public final class BeaverPoolWaterBucketItem extends BucketItem {
    public BeaverPoolWaterBucketItem(Settings settings) {
        super(Fluids.WATER, settings);
    }

    @Override
    public boolean placeFluid(@Nullable PlayerEntity player, World world, BlockPos pos, @Nullable BlockHitResult hit) {
        if (!world.isInBuildLimit(pos)
                || !world.isChunkLoaded(pos)
                || !world.getWorldBorder().contains(pos)
                || player != null && (!player.canModifyBlocks() || !world.canPlayerModifyAt(player, pos))) return false;
        if (!super.placeFluid(player, world, pos, hit)) return false;
        // Keep vanilla evaporation and waterlogging. Only an actual free-water
        // cell becomes the stationary pool block; never replace a slab or reed.
        if (world.getBlockState(pos).isOf(Blocks.WATER)
                && world.setBlockState(pos, BeaverStructures.POND_WATER.getDefaultState(), Block.NOTIFY_ALL)
                && player != null
                && world instanceof ServerWorld server) BeaverEngineering.recordPlayerPlacement(server, player, pos);
        return true;
    }

    /** Matches bucket use while also supporting an explicit clicked-block context. */
    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        PlayerEntity player = context.getPlayer();
        if (player == null) return ActionResult.PASS;
        World world = context.getWorld();
        BlockPos hitPos = context.getBlockPos(), adjacent = hitPos.offset(context.getSide());
        ItemStack stack = context.getStack();
        if (!player.canModifyBlocks()
                || !world.canPlayerModifyAt(player, hitPos)
                || !player.canPlaceOn(adjacent, context.getSide(), stack)) return ActionResult.FAIL;
        BlockPos target = world.getBlockState(hitPos).getBlock() instanceof FluidFillable ? hitPos : adjacent;
        BlockHitResult hit =
                new BlockHitResult(context.getHitPos(), context.getSide(), hitPos, context.hitsInsideBlock());
        if (!placeFluid(player, world, target, hit)) return ActionResult.FAIL;
        onEmptied(player, world, stack, target);
        if (player instanceof ServerPlayerEntity server) Criteria.PLACED_BLOCK.trigger(server, target, stack);
        player.incrementStat(Stats.USED.getOrCreateStat(this));
        player.setStackInHand(context.getHand(), BucketItem.getEmptiedStack(stack, player));
        return ActionResult.success(world.isClient);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.riversandroots.beaver_pool_water_bucket.tip")
                .formatted(Formatting.GRAY));
    }
}
