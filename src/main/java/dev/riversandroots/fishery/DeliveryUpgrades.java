package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import java.util.*;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Seven bounded attachment checks, with the existing dock owner resolving shared modules once. */
public final class DeliveryUpgrades {
    public static final DeliveryUpgradeBlock RANGE = module(DeliveryUpgradeBlock.Kind.RANGE),
            STORAGE = module(DeliveryUpgradeBlock.Kind.STORAGE),
            CRANE = module(DeliveryUpgradeBlock.Kind.CRANE);
    public static BlockEntityType<DeliveryCargoStoreBlockEntity> STORE_ENTITY;

    public record Layout(int docks, boolean range, boolean storage, boolean crane) {
        public int berths() {
            return 1 + docks;
        }

        public int maxRouteSteps() {
            return range ? RiverDeliveryRoute.MAX_STEPS : RiverDeliveryRoute.BASE_STEPS;
        }

        public int handlingTicks() {
            return crane ? 10 : 20;
        }
    }

    private DeliveryUpgrades() {}

    private static DeliveryUpgradeBlock module(DeliveryUpgradeBlock.Kind kind) {
        return new DeliveryUpgradeBlock(
                kind,
                AbstractBlock.Settings.create()
                        .mapColor(MapColor.SPRUCE_BROWN)
                        .strength(2.5F, 6)
                        .sounds(BlockSoundGroup.WOOD)
                        .nonOpaque());
    }

    public static void register() {
        String[] ids = {"delivery_range_extender", "delivery_cargo_store", "delivery_loading_crane"};
        DeliveryUpgradeBlock[] blocks = {RANGE, STORAGE, CRANE};
        for (int i = 0; i < ids.length; i++) {
            Registry.register(Registries.BLOCK, RiversAndRoots.id(ids[i]), blocks[i]);
            Registry.register(
                    Registries.ITEM, RiversAndRoots.id(ids[i]), new BlockItem(blocks[i], new Item.Settings()));
        }
        STORE_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("delivery_cargo_store"),
                FabricBlockEntityTypeBuilder.create(DeliveryCargoStoreBlockEntity::new, STORAGE)
                        .build());
    }

    public static List<BlockPos> berths(World world, BlockPos core, BlockState state) {
        if (!(state.getBlock() instanceof RiverDeliveryLandingBlock) || !FisheryUpgrades.loaded(world, core))
            return List.of();
        Direction facing = state.get(RiverDeliveryLandingBlock.FACING);
        List<BlockPos> result = new ArrayList<>();
        result.add(core.toImmutable());
        for (Direction side : new Direction[] {facing.rotateYCounterclockwise(), facing.rotateYClockwise()})
            for (int distance = 1; distance <= 2; distance++) {
                BlockPos p = core.offset(side, distance);
                if (!FisheryUpgrades.loaded(world, p)) break;
                BlockState s = world.getBlockState(p);
                // A Wagon Depot's side bays are Hitching Posts; a Delivery Landing's are Fishery Docks.
                boolean bay = state.getBlock() instanceof WagonDepotBlock
                        ? s.getBlock() instanceof HitchingPostBlock && core.equals(HitchingPostBlock.owner(world, p, s))
                        : s.getBlock() instanceof FisheryUpgradeBlock block
                                && block.kind() == FisheryUpgradeBlock.Kind.DOCK
                                && core.equals(FisheryUpgrades.owner(world, p, s));
                if (!bay) break;
                result.add(p.toImmutable());
            }
        return List.copyOf(result);
    }

    public static Layout inspect(World world, BlockPos core, BlockState state) {
        if (!(state.getBlock() instanceof RiverDeliveryLandingBlock) || !FisheryUpgrades.loaded(world, core))
            return new Layout(0, false, false, false);
        Direction facing = state.get(RiverDeliveryLandingBlock.FACING);
        BlockPos rear = core.offset(facing.getOpposite());
        return new Layout(
                Math.max(0, berths(world, core, state).size() - 1),
                belongs(world, core.up(), DeliveryUpgradeBlock.Kind.RANGE, core),
                belongs(world, rear, DeliveryUpgradeBlock.Kind.STORAGE, core),
                belongs(world, rear.up(), DeliveryUpgradeBlock.Kind.CRANE, core));
    }

    private static boolean belongs(World world, BlockPos p, DeliveryUpgradeBlock.Kind kind, BlockPos core) {
        return FisheryUpgrades.loaded(world, p)
                && world.getBlockState(p).getBlock() instanceof DeliveryUpgradeBlock block
                && block.kind() == kind
                && core.equals(owner(world, p, world.getBlockState(p)));
    }

    @Nullable
    public static BlockPos owner(World world, BlockPos p, BlockState state) {
        if (!(state.getBlock() instanceof DeliveryUpgradeBlock block)) return null;
        Direction facing = state.get(DeliveryUpgradeBlock.FACING);
        BlockPos core =
                switch (block.kind()) {
                    case RANGE -> p.down();
                    case STORAGE -> p.offset(facing);
                    case CRANE -> p.down().offset(facing);
                };
        if (!FisheryUpgrades.loaded(world, core)) return null;
        BlockState base = world.getBlockState(core);
        if (!(base.getBlock() instanceof RiverDeliveryLandingBlock)
                || base.get(RiverDeliveryLandingBlock.FACING) != facing) return null;
        if (block.kind() == DeliveryUpgradeBlock.Kind.CRANE
                && !belongs(world, p.down(), DeliveryUpgradeBlock.Kind.STORAGE, core)) return null;
        return core.toImmutable();
    }

    @Nullable
    public static DeliveryCargoStoreBlockEntity store(World world, BlockPos core, BlockState state) {
        BlockPos rear = core.offset(state.get(RiverDeliveryLandingBlock.FACING).getOpposite());
        return belongs(world, rear, DeliveryUpgradeBlock.Kind.STORAGE, core)
                        && world.getBlockEntity(rear) instanceof DeliveryCargoStoreBlockEntity store
                ? store
                : null;
    }
}
