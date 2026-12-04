package dev.riversandroots.riverkeeper;

import com.mojang.serialization.MapCodec;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

public final class RiverkeeperFootbridgeBlock extends RiverkeeperStructureBlock {
    public static final MapCodec<RiverkeeperFootbridgeBlock> CODEC = createCodec(RiverkeeperFootbridgeBlock::new);
    public static final IntProperty PART = IntProperty.of("part", 0, 5);
    /** Parts 0 to 2 are the deck, from the near end; 3 to 5 the rails above them. */
    static final int DECK_PARTS = 3;

    public RiverkeeperFootbridgeBlock(Settings settings) {
        super(settings);
    }

    @Override
    public MapCodec<RiverkeeperFootbridgeBlock> getCodec() {
        return CODEC;
    }

    @Override
    public IntProperty partProperty() {
        return PART;
    }

    /** The bridge starts at the cell you aim at and runs away from you, so it is easy to build out from a bank. */
    @Override
    public BlockPos placementCore(BlockPos clicked, Direction facing) {
        return clicked.offset(facing.getOpposite());
    }

    /** The three deck cells must be carried by legs or an arch over deep water, like any boardwalk. */
    @Override
    protected boolean isCarried(World world, BlockPos core, Direction facing, @Nullable PlayerEntity player) {
        Set<BlockPos> decks = new HashSet<>();
        for (int part = 0; part < DECK_PARTS; part++) decks.add(core.add(layout().offset(part, facing)));
        return DeckSupports.reachable(world, decks, player);
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        if (state.get(PART) < DECK_PARTS && !old.isOf(this)) DeckSupports.queue(world, pos);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (state.get(PART) < DECK_PARTS && !next.isOf(this)) DeckSupports.queue(world, pos);
        super.onStateReplaced(state, world, pos, next, moved);
    }

    @Override
    public RiverkeeperStructureGeometry.Layout layout() {
        return RiverkeeperStructureGeometry.FOOTBRIDGE;
    }
}
