package dev.riversandroots.nesting;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronHabitat;
import dev.riversandroots.entity.HeronPopulation;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Registration and loaded-area-only nest queries shared by the bird and its nest. */
public final class Nesting {
    public static final HeronNestBlock HERON_NEST = Registry.register(
            Registries.BLOCK,
            RiversAndRoots.id("heron_nest"),
            new HeronNestBlock(
                    AbstractBlock.Settings.create().strength(.4F).nonOpaque().sounds(BlockSoundGroup.GRASS)));
    public static final Item HERON_NEST_ITEM = Registry.register(
            Registries.ITEM, RiversAndRoots.id("heron_nest"), new BlockItem(HERON_NEST, new Item.Settings()));
    public static final BlockEntityType<HeronNestBlockEntity> NEST_ENTITY = Registry.register(
            Registries.BLOCK_ENTITY_TYPE,
            RiversAndRoots.id("heron_nest"),
            FabricBlockEntityTypeBuilder.create(HeronNestBlockEntity::new, HERON_NEST)
                    .build());

    private Nesting() {}

    public static void register() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.NATURAL).register(entries -> entries.add(HERON_NEST_ITEM));
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
            if (!world.isClient && world.getBlockState(pos).isOf(HERON_NEST)) alertParents(world, pos, player);
            return ActionResult.PASS;
        });
    }

    public static boolean enabled() {
        return RiversAndRoots.CONFIG == null || RiversAndRoots.CONFIG.heronNestingEnabled;
    }

    public static int hatchTicks() {
        return RiversAndRoots.CONFIG == null ? 6000 : RiversAndRoots.CONFIG.heronEggHatchTicks;
    }

    public static int growthTicks() {
        return RiversAndRoots.CONFIG == null ? 12000 : RiversAndRoots.CONFIG.heronChickGrowthTicks;
    }

    public static int populationCap() {
        return HeronPopulation.MAX_PER_CHUNK;
    }

    public static void alertParents(World world, BlockPos home, PlayerEntity player) {
        if (!(world instanceof ServerWorld server)) return;
        HeronNestBlockEntity nest = nest(world, home);
        for (HeronEntity bird :
                server.getEntitiesByClass(HeronEntity.class, new Box(home).expand(48, 24, 48), HeronEntity::isAlive)) {
            if (home.equals(bird.getNestPos()) || nest != null && nest.isParent(bird)) bird.defendNest(player, home);
        }
    }

    public static int nearbyHerons(ServerWorld world, BlockPos pos) {
        return world.getEntitiesByClass(HeronEntity.class, new Box(pos).expand(24, 8, 24), HeronEntity::isAlive)
                .size();
    }

    /** Player-placed nests may be a few blocks back from the immediate bank. */
    public static boolean nearWater(World world, BlockPos pos) {
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dz * dz > 16) continue;
                for (int dy = -1; dy <= 0; dy++) {
                    BlockPos p = pos.add(dx, dy, dz);
                    if (world.isChunkLoaded(p) && HeronHabitat.isWater(world, p)) return true;
                }
            }
        return false;
    }

    public static boolean validSite(World world, BlockPos pos) {
        return world.isChunkLoaded(pos)
                && world.getFluidState(pos).isEmpty()
                && world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP)
                && nearWater(world, pos);
    }

    @Nullable
    public static HeronNestBlockEntity nest(World world, @Nullable BlockPos pos) {
        return pos != null && world.isChunkLoaded(pos) && world.getBlockEntity(pos) instanceof HeronNestBlockEntity nest
                ? nest
                : null;
    }

    /** Bounded local search; it never forces an unloaded chunk to be read. */
    @Nullable
    public static BlockPos findEmptyNest(ServerWorld world, BlockPos origin, int radius) {
        BlockPos found = null;
        double distance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos pos = origin.add(dx, dy, dz);
                    if (!world.isChunkLoaded(pos)) continue;
                    if (world.getBlockState(pos).isOf(HERON_NEST)
                            && world.getBlockState(pos).get(HeronNestBlock.EGGS) == 0
                            && validSite(world, pos)
                            && !hasChicks(world, pos)) {
                        double d = origin.getSquaredDistance(pos);
                        if (d < distance) {
                            found = pos;
                            distance = d;
                        }
                    }
                }
            }
        return found;
    }

    public static boolean hasChicks(ServerWorld world, BlockPos pos) {
        return !world.getEntitiesByClass(
                        HeronEntity.class,
                        new Box(pos).expand(8, 4, 8),
                        bird -> bird.isAlive() && bird.isBaby() && pos.equals(bird.getNestPos()))
                .isEmpty();
    }
}
