package dev.riversandroots.riverkeeper;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

/**
 * The Boardwalk Corner is gone; straight boardwalks do the same job. Its id stays registered only so that old worlds
 * load: every corner turns into a straight boardwalk, keeping its facing and water, when its chunk loads, and corner
 * items turn into boardwalks as soon as a player carries them.
 */
final class LegacyBoardwalkCorner {
    private static boolean registered;

    private LegacyBoardwalkCorner() {}

    /** The straight boardwalk standing where {@code corner} stood. */
    static BlockState straight(BlockState corner) {
        return RiverkeeperBuildings.BOARDWALK
                .getDefaultState()
                .with(RiverkeeperBoardwalkBlock.FACING, corner.get(RiverkeeperBoardwalkBlock.FACING))
                .with(RiverkeeperBoardwalkBlock.WATERLOGGED, corner.get(RiverkeeperBoardwalkBlock.WATERLOGGED));
    }

    static void register() {
        if (registered) return;
        registered = true;
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk) -> world.getServer().execute(() -> {
                    if (world.getChunkManager().getWorldChunk(chunk.getPos().x, chunk.getPos().z) == chunk)
                        convert(world, chunk);
                }));
    }

    /** Turns every corner in {@code chunk} into a straight boardwalk. Sections without one are skipped unread. */
    static int convert(ServerWorld world, WorldChunk chunk) {
        int converted = 0;
        var sections = chunk.getSectionArray();
        for (int section = 0; section < sections.length; section++) {
            var contents = sections[section];
            if (contents.isEmpty() || !contents.hasAny(state -> state.isOf(RiverkeeperBuildings.BOARDWALK_CORNER)))
                continue;
            int bottom = world.getBottomY() + section * 16;
            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++) {
                        BlockState state = contents.getBlockState(x, y, z);
                        if (!state.isOf(RiverkeeperBuildings.BOARDWALK_CORNER)) continue;
                        BlockPos pos = new BlockPos(
                                chunk.getPos().getStartX() + x,
                                bottom + y,
                                chunk.getPos().getStartZ() + z);
                        world.setBlockState(pos, straight(state), Block.NOTIFY_LISTENERS);
                        converted++;
                    }
        }
        return converted;
    }

    /** A corner item from an old world: carried by a player, it becomes the same number of straight boardwalks. */
    static final class CornerItem extends Item {
        CornerItem(Settings settings) {
            super(settings);
        }

        @Override
        public void inventoryTick(ItemStack stack, World world, Entity entity, int slot, boolean selected) {
            if (world.isClient || !(entity instanceof PlayerEntity player)) return;
            var inventory = player.getInventory();
            for (int i = 0; i < inventory.size(); i++)
                if (inventory.getStack(i) == stack) {
                    inventory.setStack(i, new ItemStack(RiverkeeperBuildings.BOARDWALK, stack.getCount()));
                    return;
                }
        }
    }
}
