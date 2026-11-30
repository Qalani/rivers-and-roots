package dev.riversandroots.riverkeeper;

import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** Static, cell-local shapes: querying these decorations never scans the world. */
final class RiverkeeperShapes {
    private RiverkeeperShapes() {}

    static VoxelShape[] horizontal(VoxelShape north) {
        VoxelShape[] result = new VoxelShape[4];
        for (Direction facing : Direction.Type.HORIZONTAL) {
            int turns =
                    switch (facing) {
                        case EAST -> 1;
                        case SOUTH -> 2;
                        case WEST -> 3;
                        default -> 0;
                    };
            VoxelShape rotated = VoxelShapes.empty();
            for (var box : north.getBoundingBoxes()) {
                double minX = box.minX, minZ = box.minZ, maxX = box.maxX, maxZ = box.maxZ;
                for (int n = 0; n < turns; n++) {
                    double nextMinX = 1 - maxZ, nextMaxX = 1 - minZ;
                    minZ = minX;
                    maxZ = maxX;
                    minX = nextMinX;
                    maxX = nextMaxX;
                }
                rotated = VoxelShapes.union(rotated, VoxelShapes.cuboid(minX, box.minY, minZ, maxX, box.maxY, maxZ));
            }
            result[facing.getHorizontal()] = rotated.simplify();
        }
        return result;
    }
}
