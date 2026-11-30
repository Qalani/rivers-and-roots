package dev.riversandroots.riverkeeper;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** Model contract: every visible/colliding part has a real, local host block. */
public final class RiverkeeperStructureGeometry {
    public static final Layout FOOTBRIDGE = bridge();
    public static final Layout VIEWING_HIDE = hide();

    private RiverkeeperStructureGeometry() {}

    public static final class Layout {
        private final List<BlockPos> offsets;
        private final VoxelShape[][] shapes;

        private Layout(List<BlockPos> offsets, List<VoxelShape> northShapes) {
            this.offsets = List.copyOf(offsets);
            shapes = northShapes.stream().map(RiverkeeperShapes::horizontal).toArray(VoxelShape[][]::new);
        }

        public int size() {
            return offsets.size();
        }

        public BlockPos offset(int part, Direction facing) {
            BlockPos local = offsets.get(part);
            return switch (facing) {
                case EAST -> new BlockPos(-local.getZ(), local.getY(), local.getX());
                case SOUTH -> new BlockPos(-local.getX(), local.getY(), -local.getZ());
                case WEST -> new BlockPos(local.getZ(), local.getY(), -local.getX());
                default -> local;
            };
        }

        public VoxelShape shape(int part, Direction facing) {
            return shapes[part][facing.getHorizontal()];
        }
    }

    private static VoxelShape deck() {
        return VoxelShapes.union(
                        Block.createCuboidShape(0, 12, 0, 16, 16, 16),
                        Block.createCuboidShape(1, 0, 1, 3, 12, 3),
                        Block.createCuboidShape(13, 0, 1, 15, 12, 3),
                        Block.createCuboidShape(1, 0, 13, 3, 12, 15),
                        Block.createCuboidShape(13, 0, 13, 15, 12, 15))
                .simplify();
    }

    private static Layout bridge() {
        VoxelShape deck = deck(),
                rails =
                        VoxelShapes.union(
                                        Block.createCuboidShape(0, 0, 0, 1, 12, 16),
                                        Block.createCuboidShape(15, 0, 0, 16, 12, 16))
                                .simplify();
        return new Layout(
                List.of(
                        BlockPos.ORIGIN,
                        new BlockPos(0, 0, -1),
                        new BlockPos(0, 0, 1),
                        new BlockPos(0, 1, 0),
                        new BlockPos(0, 1, -1),
                        new BlockPos(0, 1, 1)),
                List.of(deck, deck, deck, rails, rails, rails));
    }

    private static Layout hide() {
        List<BlockPos> cells = new ArrayList<>();
        List<VoxelShape> shapes = new ArrayList<>();
        cells.add(BlockPos.ORIGIN);
        shapes.add(deck());
        for (int z = -1; z <= 1; z++)
            for (int x = -1; x <= 1; x++)
                if (x != 0 || z != 0) {
                    cells.add(new BlockPos(x, 0, z));
                    shapes.add(deck());
                }
        for (int y = 1; y <= 2; y++)
            for (int z = -1; z <= 1; z++)
                for (int x = -1; x <= 1; x++) {
                    if ((x == 0 && z == 0) || (x == 0 && z == -1)) continue; // Air inside and through the open doorway.
                    cells.add(new BlockPos(x, y, z));
                    shapes.add(wall(x, z, y == 2));
                }
        for (int z = -1; z <= 1; z++)
            for (int x = -1; x <= 1; x++) {
                cells.add(new BlockPos(x, 3, z));
                VoxelShape roof = VoxelShapes.empty();
                for (int dx = 0; dx < 16; dx += 2) {
                    double across = (x + 1) * 16 + dx + 1;
                    double top = 3 + 9 * (1 - Math.abs(across - 24) / 24);
                    roof = VoxelShapes.union(roof, Block.createCuboidShape(dx, 0, 0, dx + 2, top, 16));
                }
                shapes.add(roof.simplify());
            }
        if (cells.size() != 32) throw new IllegalStateException("Viewing hide must match its 32 model parts");
        return new Layout(cells, shapes);
    }

    private static VoxelShape wall(int x, int z, boolean window) {
        VoxelShape result = VoxelShapes.empty();
        if (x != 0) {
            double min = x < 0 ? 0 : 14, max = x < 0 ? 2 : 16;
            if (window)
                result = VoxelShapes.union(
                        result,
                        Block.createCuboidShape(min, 0, 0, max, 2, 16),
                        Block.createCuboidShape(min, 14, 0, max, 16, 16));
            else result = VoxelShapes.union(result, Block.createCuboidShape(min, 0, 0, max, 16, 16));
        }
        if (z != 0) {
            double min = z < 0 ? 0 : 14, max = z < 0 ? 2 : 16;
            if (window)
                result = VoxelShapes.union(
                        result,
                        Block.createCuboidShape(0, 0, min, 16, 2, max),
                        Block.createCuboidShape(0, 14, min, 16, 16, max));
            else result = VoxelShapes.union(result, Block.createCuboidShape(0, 0, min, 16, 16, max));
        }
        if (window && x != 0 && z != 0)
            result = VoxelShapes.union(
                    result,
                    Block.createCuboidShape(x < 0 ? 0 : 13, 0, z < 0 ? 0 : 13, x < 0 ? 3 : 16, 16, z < 0 ? 3 : 16));
        if (window && z == -1 && x != 0)
            result = VoxelShapes.union(result, Block.createCuboidShape(x < 0 ? 14 : 0, 0, 0, x < 0 ? 16 : 2, 16, 2));
        return result.simplify();
    }
}
