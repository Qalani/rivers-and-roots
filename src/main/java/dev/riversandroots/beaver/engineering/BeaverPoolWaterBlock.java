package dev.riversandroots.beaver.engineering;

import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.block.*;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;

/** Owned water: ordinary water fluid rendering/swimming, bounded by the colony's pool ledger. */
public final class BeaverPoolWaterBlock extends Block implements FluidDrainable {
    public static final MapCodec<BeaverPoolWaterBlock> CODEC = createCodec(BeaverPoolWaterBlock::new);

    public BeaverPoolWaterBlock(Settings settings) {
        super(settings);
    }

    @Override
    public MapCodec<BeaverPoolWaterBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return Fluids.WATER.getStill(false);
    }

    @Override
    protected BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.INVISIBLE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return VoxelShapes.empty();
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return VoxelShapes.empty();
    }

    @Override
    public ItemStack tryDrainFluid(
            net.minecraft.entity.player.PlayerEntity player, WorldAccess world, BlockPos pos, BlockState state) {
        if (!world.isClient()) world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        return new ItemStack(Items.WATER_BUCKET);
    }

    @Override
    public Optional<SoundEvent> getBucketFillSound() {
        return Optional.of(SoundEvents.ITEM_BUCKET_FILL);
    }
}
