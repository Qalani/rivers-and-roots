package dev.riversandroots.beaver.engineering;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** One immutable contour supplies both the fitted mud mesh and its per-cell collision. */
public final class BeaverLodgeGeometry {
    public static final int PART_COUNT = 18;
    private static final List<BlockPos> OFFSETS = offsets();
    private static final BlockPos[][] ROTATED_OFFSETS = rotatedOffsets();
    private static final VoxelShape[][] SHAPES = shapes();
    private static final List<List<Box>> LOCAL_BOXES = localBoxes();

    private BeaverLodgeGeometry() {}

    public static BlockPos offset(int part, Direction facing) {
        return ROTATED_OFFSETS[facing.getHorizontal()][part];
    }

    public static VoxelShape shape(int part, Direction facing) {
        return SHAPES[facing.getHorizontal()][part];
    }

    public static boolean hasPart(int part) {
        return !SHAPES[Direction.NORTH.getHorizontal()][part].isEmpty();
    }

    public static int physicalPartCount() {
        int count = 0;
        for (int n = 0; n < PART_COUNT; n++) if (hasPart(n)) count++;
        return count;
    }

    public static List<Box> worldBoxes(BlockPos core, Direction facing) {
        var result = new ArrayList<Box>();
        for (Box box : LOCAL_BOXES.get(facing.getHorizontal())) result.add(box.offset(core));
        return result;
    }
    /** Construction checks reuse the finite baked geometry instead of rebuilding its boxes for every animal. */
    public static boolean intersects(BlockPos core, Direction facing, Box body) {
        Box local = body.offset(-core.getX(), -core.getY(), -core.getZ());
        for (Box box : LOCAL_BOXES.get(facing.getHorizontal())) if (box.intersects(local)) return true;
        return false;
    }

    private static List<BlockPos> offsets() {
        var result = new ArrayList<BlockPos>();
        result.add(BlockPos.ORIGIN);
        for (int y = 0; y <= 1; y++)
            for (int z = -1; z <= 1; z++)
                for (int x = -1; x <= 1; x++) if (x != 0 || y != 0 || z != 0) result.add(new BlockPos(x, y, z));
        return List.copyOf(result);
    }

    private static BlockPos[][] rotatedOffsets() {
        var result = new BlockPos[4][PART_COUNT];
        for (Direction facing : Direction.Type.HORIZONTAL)
            for (int part = 0; part < PART_COUNT; part++) {
                BlockPos p = OFFSETS.get(part);
                int x = p.getX(), z = p.getZ();
                int turns =
                        switch (facing) {
                            case EAST -> 1;
                            case SOUTH -> 2;
                            case WEST -> 3;
                            default -> 0;
                        };
                for (int n = 0; n < turns; n++) {
                    int next = -z;
                    z = x;
                    x = next;
                }
                result[facing.getHorizontal()][part] = new BlockPos(x, p.getY(), z);
            }
        return result;
    }

    private static List<List<Box>> localBoxes() {
        var result = new ArrayList<List<Box>>();
        for (int index = 0; index < 4; index++) {
            Direction facing = Direction.fromHorizontal(index);
            var boxes = new ArrayList<Box>();
            for (int part = 0; part < PART_COUNT; part++)
                for (Box box : shape(part, facing).getBoundingBoxes()) boxes.add(box.offset(offset(part, facing)));
            result.add(List.copyOf(boxes));
        }
        return List.copyOf(result);
    }

    private static VoxelShape[][] shapes() {
        JsonObject contour;
        try (var stream = BeaverLodgeGeometry.class.getResourceAsStream(
                "/assets/riversandroots/models/block/beaver_lodge_mesh.json")) {
            if (stream == null) throw new IllegalStateException("Missing lodge contour");
            contour = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject()
                    .getAsJsonObject("interior_geometry");
        } catch (Exception error) {
            throw new IllegalStateException("Cannot load the fitted lodge collision contour", error);
        }
        double[] xs = contour.getAsJsonArray("roof_x").asList().stream()
                .mapToDouble(e -> e.getAsDouble())
                .toArray();
        double[] zs = contour.getAsJsonArray("roof_z").asList().stream()
                .mapToDouble(e -> e.getAsDouble())
                .toArray();
        var rows = contour.getAsJsonArray("roof_heights");
        double[][] heights = new double[xs.length][zs.length];
        if (xs.length < 2 || xs.length > 64 || zs.length < 2 || zs.length > 64 || rows.size() != xs.length)
            throw new IllegalStateException("Invalid lodge contour dimensions");
        for (int x = 0; x < xs.length; x++)
            for (int z = 0; z < zs.length; z++)
                heights[x][z] = rows.get(x).getAsJsonArray().get(z).getAsDouble();
        double thickness = contour.get("shell_thickness").getAsDouble();
        var boxes = new ArrayList<Box>();
        // Each two-pixel sample is a conservative local approximation of the actual
        // two triangles. Horizontal seams are split into their real owning cells.
        boxes.add(new Box(-1, 0, -1, 2, 1 / 16.0, 2));
        for (int ix = 0; ix < xs.length - 1; ix++)
            for (int iz = 0; iz < zs.length - 1; iz++) {
                double width = xs[ix + 1] - xs[ix], depth = zs[iz + 1] - zs[iz];
                int nx = Math.max(1, (int) Math.ceil(width / 2)), nz = Math.max(1, (int) Math.ceil(depth / 2));
                for (int sx = 0; sx < nx; sx++)
                    for (int sz = 0; sz < nz; sz++) {
                        double u0 = (double) sx / nx,
                                u1 = (double) (sx + 1) / nx,
                                v0 = (double) sz / nz,
                                v1 = (double) (sz + 1) / nz;
                        double a = height(heights, ix, iz, u0, v0),
                                b = height(heights, ix, iz, u1, v0),
                                c = height(heights, ix, iz, u1, v1),
                                d = height(heights, ix, iz, u0, v1);
                        double low = Math.floor(Math.min(Math.min(a, b), Math.min(c, d)) * 4) / 4,
                                high = Math.ceil((Math.max(Math.max(a, b), Math.max(c, d)) + thickness) * 4) / 4;
                        boxes.add(new Box(
                                (xs[ix] + width * u0) / 16,
                                low / 16,
                                (zs[iz] + depth * v0) / 16,
                                (xs[ix] + width * u1) / 16,
                                high / 16,
                                (zs[iz] + depth * v1) / 16));
                    }
            }
        VoxelShape[][] result = new VoxelShape[4][PART_COUNT];
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (int part = 0; part < PART_COUNT; part++) {
                BlockPos offset = offset(part, facing);
                Box cell = new Box(offset);
                var slices = new ArrayList<VoxelShape>();
                for (Box source : boxes) {
                    Box rotated = rotate(source, facing);
                    if (!rotated.intersects(cell)) continue;
                    double x0 = Math.max(rotated.minX, cell.minX) - offset.getX(),
                            x1 = Math.min(rotated.maxX, cell.maxX) - offset.getX(),
                            y0 = Math.max(rotated.minY, cell.minY) - offset.getY(),
                            y1 = Math.min(rotated.maxY, cell.maxY) - offset.getY(),
                            z0 = Math.max(rotated.minZ, cell.minZ) - offset.getZ(),
                            z1 = Math.min(rotated.maxZ, cell.maxZ) - offset.getZ();
                    if (x1 > x0 && y1 > y0 && z1 > z0) slices.add(VoxelShapes.cuboid(x0, y0, z0, x1, y1, z1));
                }
                result[facing.getHorizontal()][part] = slices.isEmpty()
                        ? VoxelShapes.empty()
                        : VoxelShapes.union(
                                        slices.getFirst(),
                                        slices.subList(1, slices.size()).toArray(VoxelShape[]::new))
                                .simplify();
            }
        }
        return result;
    }

    private static double height(double[][] h, int x, int z, double u, double v) {
        // The mesh's diagonal runs from (0,0) to (1,1), so use its same triangles.
        if (v >= u) return h[x][z] + v * (h[x][z + 1] - h[x][z]) + u * (h[x + 1][z + 1] - h[x][z + 1]);
        return h[x][z] + u * (h[x + 1][z] - h[x][z]) + v * (h[x + 1][z + 1] - h[x + 1][z]);
    }

    private static Box rotate(Box box, Direction facing) {
        double x0 = box.minX, z0 = box.minZ, x1 = box.maxX, z1 = box.maxZ;
        int turns =
                switch (facing) {
                    case EAST -> 1;
                    case SOUTH -> 2;
                    case WEST -> 3;
                    default -> 0;
                };
        for (int n = 0; n < turns; n++) {
            double next0 = 1 - z1, next1 = 1 - z0;
            z0 = x0;
            z1 = x1;
            x0 = next0;
            x1 = next1;
        }
        return new Box(x0, box.minY, z0, x1, box.maxY, z1);
    }
}
