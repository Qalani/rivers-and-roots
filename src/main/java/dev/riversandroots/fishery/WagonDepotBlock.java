package dev.riversandroots.fishery;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.World;

/**
 * A low timber loading deck on open ground: the overland counterpart of the Delivery Landing. Its front faces the
 * drivable ground where a Cargo Wagon parks; the same worker, cargo menu, filters, upgrades and hub routes apply.
 */
public final class WagonDepotBlock extends RiverDeliveryLandingBlock {
    public static final MapCodec<WagonDepotBlock> CODEC = createCodec(WagonDepotBlock::new);
    /** Deck top at ten pixels, with four corner hitching posts reaching the top of the block. */
    static final VoxelShape SHAPE = VoxelShapes.union(
            createCuboidShape(0, 0, 0, 16, 10, 16),
            createCuboidShape(1, 10, 1, 3, 16, 3),
            createCuboidShape(13, 10, 1, 15, 16, 3),
            createCuboidShape(1, 10, 13, 3, 16, 15),
            createCuboidShape(13, 10, 13, 15, 16, 15));

    public WagonDepotBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected boolean waterlogged(ItemPlacementContext context) {
        return false;
    }

    /** Placement hint shared by client prediction and the server; never obtains missing chunks. */
    @Override
    protected boolean clearFront(World world, BlockPos pos) {
        return LandRoutes.drivable(world, pos);
    }

    @Override
    protected String placedMessage(World world, BlockPos pos, BlockState state) {
        String direction = state.get(FACING).asString();
        String problem = LandRoutes.problem(world, pos.offset(state.get(FACING)));
        return problem == null
                ? "Depot ready: the copper arrow and teal edge face " + direction + ", towards the wagon bay."
                : "The copper arrow points " + direction + ", but a wagon cannot park there: " + problem + ".";
    }

    @Override
    protected VoxelShape shape(BlockState state) {
        return SHAPE;
    }
}
