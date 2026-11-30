package dev.riversandroots.fishery;

import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** A bounded, physical multiblock layout. It never loads terrain to discover attachments. */
public final class FisheryUpgrades {
    public record Layout(boolean landing, int docks, boolean scanner, boolean storage) {
        public static final Layout EMPTY = new Layout(false, 0, false, false);

        public int berths() {
            return landing ? 1 + docks : 0;
        }
    }

    private FisheryUpgrades() {}

    /** The bank building faces a landing one block forward and one block lower. */
    public static BlockPos landingPosition(BlockPos core, BlockState state) {
        return core.offset(state.get(SustainableFisheryBlock.FACING)).down();
    }

    public static java.util.List<BlockPos> berthPositions(World world, BlockPos core, BlockState state) {
        if (!(state.getBlock() instanceof SustainableFisheryBlock)) return java.util.List.of();
        BlockPos landing = landingPosition(core, state);
        if (!belongsTo(world, landing, FisheryUpgradeBlock.Kind.LANDING, core)) return java.util.List.of();
        java.util.List<BlockPos> result = new java.util.ArrayList<>();
        result.add(landing);
        result.addAll(dockPositions(world, core, state));
        return java.util.List.copyOf(result);
    }

    public static java.util.List<BlockPos> dockPositions(World world, BlockPos core, BlockState state) {
        java.util.List<BlockPos> docks = new java.util.ArrayList<>();
        if (!(state.getBlock() instanceof SustainableFisheryBlock)) return docks;
        Direction facing = state.get(SustainableFisheryBlock.FACING);
        BlockPos landing = landingPosition(core, state);
        if (!belongsTo(world, landing, FisheryUpgradeBlock.Kind.LANDING, core)) return java.util.List.of();
        for (Direction side : new Direction[] {facing.rotateYCounterclockwise(), facing.rotateYClockwise()}) {
            for (int distance = 1; distance <= 2; distance++) {
                BlockPos at = landing.offset(side, distance);
                if (!belongsTo(world, at, FisheryUpgradeBlock.Kind.DOCK, core)) break;
                docks.add(at.toImmutable());
            }
        }
        return java.util.List.copyOf(docks);
    }

    public static Layout inspect(World world, BlockPos core, BlockState state) {
        if (!(state.getBlock() instanceof SustainableFisheryBlock) || !loaded(world, core)) return Layout.EMPTY;
        Direction facing = state.get(SustainableFisheryBlock.FACING);
        boolean landing = belongsTo(world, landingPosition(core, state), FisheryUpgradeBlock.Kind.LANDING, core);
        return new Layout(
                landing,
                dockPositions(world, core, state).size(),
                belongsTo(world, core.up(), FisheryUpgradeBlock.Kind.SCANNER, core),
                belongsTo(world, core.offset(facing.getOpposite()), FisheryUpgradeBlock.Kind.STORAGE, core));
    }

    private static boolean belongsTo(World world, BlockPos pos, FisheryUpgradeBlock.Kind kind, BlockPos core) {
        if (!loaded(world, pos)) return false;
        BlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof FisheryUpgradeBlock module
                && module.kind() == kind
                && core.equals(owner(world, pos, state));
    }

    @Nullable
    public static BlockPos owner(World world, BlockPos modulePos, BlockState state) {
        if (!(state.getBlock() instanceof FisheryUpgradeBlock module)) return null;
        Direction facing = state.get(FisheryUpgradeBlock.FACING);
        if (module.kind() == FisheryUpgradeBlock.Kind.SCANNER)
            return coreFacing(world, modulePos.down(), facing) ? modulePos.down() : null;
        if (module.kind() == FisheryUpgradeBlock.Kind.STORAGE)
            return coreFacing(world, modulePos.offset(facing), facing) ? modulePos.offset(facing) : null;
        // Berths belong in actual water. Dry/decorative and obsolete bank-level docks do not grant production.
        if (!state.get(FisheryUpgradeBlock.WATERLOGGED)) return null;
        if (module.kind() == FisheryUpgradeBlock.Kind.LANDING) {
            BlockPos core = modulePos.offset(facing.getOpposite()).up();
            return coreFacing(world, core, facing) ? core : null;
        }
        // Resolve an adjacent landing before a second wing. One berth can never benefit two fisheries.
        for (int distance = 1; distance <= 2; distance++) {
            for (Direction side : new Direction[] {facing.rotateYClockwise(), facing.rotateYCounterclockwise()}) {
                BlockPos landingPos = modulePos.offset(side, distance);
                if (!loaded(world, landingPos)) continue;
                BlockState landing = world.getBlockState(landingPos);
                if (landing.getBlock() instanceof RiverDeliveryLandingBlock
                        && landing.get(RiverDeliveryLandingBlock.FACING) == facing
                        && landing.get(RiverDeliveryLandingBlock.WATERLOGGED)) {
                    if (distance == 2) {
                        BlockPos middle = modulePos.offset(side);
                        if (!loaded(world, middle)) continue;
                        BlockState bridge = world.getBlockState(middle);
                        if (!(bridge.getBlock() instanceof FisheryUpgradeBlock wing)
                                || wing.kind() != FisheryUpgradeBlock.Kind.DOCK
                                || bridge.get(FisheryUpgradeBlock.FACING) != facing
                                || !landingPos.equals(owner(world, middle, bridge))) continue;
                    }
                    return landingPos.toImmutable();
                }
                if (!(landing.getBlock() instanceof FisheryUpgradeBlock link)
                        || link.kind() != FisheryUpgradeBlock.Kind.LANDING
                        || landing.get(FisheryUpgradeBlock.FACING) != facing) continue;
                BlockPos core = owner(world, landingPos, landing);
                if (core == null) continue;
                if (distance == 2) {
                    BlockPos middle = modulePos.offset(side);
                    if (!loaded(world, middle)) continue;
                    BlockState bridge = world.getBlockState(middle);
                    if (!(bridge.getBlock() instanceof FisheryUpgradeBlock wing)
                            || wing.kind() != FisheryUpgradeBlock.Kind.DOCK
                            || bridge.get(FisheryUpgradeBlock.FACING) != facing
                            || !core.equals(owner(world, middle, bridge))) continue;
                }
                return core.toImmutable();
            }
        }
        return null;
    }

    private static boolean coreFacing(World world, BlockPos core, Direction facing) {
        if (!loaded(world, core)) return false;
        BlockState state = world.getBlockState(core);
        return state.getBlock() instanceof SustainableFisheryBlock
                && state.get(SustainableFisheryBlock.FACING) == facing;
    }

    public static boolean loaded(World world, BlockPos pos) {
        return world.getChunkManager()
                        .getChunk(pos.getX() >> 4, pos.getZ() >> 4, net.minecraft.world.chunk.ChunkStatus.FULL, false)
                != null;
    }

    /** Move exact stacks to the attached crate. Removal is performed only after insertion succeeds. */
    public static void transferCatch(SustainableFisheryBlockEntity fishery) {
        World world = fishery.getWorld();
        if (world == null || world.isClient) return;
        BlockState core = fishery.getCachedState();
        BlockPos store =
                fishery.getPos().offset(core.get(SustainableFisheryBlock.FACING).getOpposite());
        if (!belongsTo(world, store, FisheryUpgradeBlock.Kind.STORAGE, fishery.getPos())
                || !(world.getBlockEntity(store) instanceof FisheryCatchStoreBlockEntity target)) return;
        for (int slot = 0; slot < fishery.size(); slot++) {
            ItemStack stack = fishery.getStack(slot);
            if (stack.isEmpty() || !SustainableFisheryBlockEntity.isFish(stack)) continue;
            int moved = target.accept(stack);
            if (moved > 0) {
                fishery.removeStack(slot, moved);
                fishery.markDirty();
            }
        }
    }
}
