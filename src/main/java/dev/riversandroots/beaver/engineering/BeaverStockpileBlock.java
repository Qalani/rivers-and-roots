package dev.riversandroots.beaver.engineering;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.*;

/** Two-block timber stacks; the four silhouettes reflect the shared colony store. */
public final class BeaverStockpileBlock extends BlockWithEntity {
    public static final MapCodec<BeaverStockpileBlock> CODEC = createCodec(BeaverStockpileBlock::new);
    public static final DirectionProperty FACING = HorizontalFacingBlock.FACING;
    public static final IntProperty LEVEL = IntProperty.of("level", 0, 3);
    private static final VoxelShape[] SHAPES = {
        Block.createCuboidShape(-8, 0, -8, 24, 4, 24),
        Block.createCuboidShape(-8, 0, -8, 24, 8, 24),
        Block.createCuboidShape(-8, 0, -8, 24, 16, 24),
        Block.createCuboidShape(-8, 0, -8, 24, 28, 24)
    };

    public BeaverStockpileBlock(Settings settings) {
        super(settings);
        setDefaultState(
                stateManager.getDefaultState().with(FACING, Direction.NORTH).with(LEVEL, 0));
    }

    @Override
    public MapCodec<BeaverStockpileBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> b) {
        b.add(FACING, LEVEL);
    }

    @Override
    protected BlockRenderType getRenderType(BlockState s) {
        return BlockRenderType.MODEL;
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos p, BlockState s) {
        return new BeaverStockpileBlockEntity(p, s);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext c) {
        var saved = c.getStack().get(DataComponentTypes.BLOCK_ENTITY_DATA);
        int timber = saved == null ? 0 : saved.copyNbt().getInt("Timber");
        return getDefaultState()
                .with(FACING, c.getHorizontalPlayerFacing().getOpposite())
                .with(LEVEL, BeaverStockpileBlockEntity.levelFor(timber));
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState s, BlockView w, BlockPos p, ShapeContext c) {
        return SHAPES[s.get(LEVEL)];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState s, BlockView w, BlockPos p, ShapeContext c) {
        return SHAPES[s.get(LEVEL)];
    }

    @Override
    protected ActionResult onUse(BlockState s, World w, BlockPos p, PlayerEntity player, BlockHitResult hit) {
        if (w instanceof ServerWorld server && w.getBlockEntity(p) instanceof BeaverStockpileBlockEntity pile) {
            String message = "Stockpile — " + pile.levelName() + ": " + pile.timber() + " timber units.";
            if (pile.colony() != null) {
                var habitat = BeaverEngineering.habitat(server, pile.colony());
                if (habitat != null) message += " " + habitat.notice();
            } else message += " A nearby colony can use this staging pile.";
            player.sendMessage(Text.literal(message), true);
        }
        return ActionResult.success(w.isClient);
    }

    @Override
    protected List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder context) {
        List<ItemStack> drops = super.getDroppedStacks(state, context);
        if (context.getOptional(LootContextParameters.BLOCK_ENTITY) instanceof BeaverStockpileBlockEntity pile
                && pile.timber() > 0) {
            ItemStack filled = filledStockpile(pile.timber());
            for (ItemStack stack : drops)
                if (stack.isOf(asItem())) {
                    stack.set(DataComponentTypes.BLOCK_ENTITY_DATA, filled.get(DataComponentTypes.BLOCK_ENTITY_DATA));
                    stack.set(DataComponentTypes.MAX_STACK_SIZE, 1);
                }
        }
        return drops;
    }
    /** Movable finite timber, shared by normal breaking and verified overflow delivery. */
    public static ItemStack filledStockpile(int quantity) {
        ItemStack stack = new ItemStack(BeaverStructures.STOCKPILE);
        int timber = Math.clamp(quantity, 0, BeaverStockpileBlockEntity.CAPACITY);
        if (timber > 0) {
            NbtCompound saved = new NbtCompound();
            saved.putString(
                    "id",
                    Registries.BLOCK_ENTITY_TYPE
                            .getId(BeaverStructures.STOCKPILE_ENTITY)
                            .toString());
            saved.putInt("Timber", timber);
            stack.set(DataComponentTypes.BLOCK_ENTITY_DATA, NbtComponent.of(saved));
            stack.set(DataComponentTypes.MAX_STACK_SIZE, 1);
        }
        return stack;
    }
}
