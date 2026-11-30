package dev.riversandroots.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.ShapeContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

/** Cross-checks actual runtime collision against the independently generated resource models. */
public final class GnawedLogGeometryGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "gnawed_log_real_recess", tickLimit = 20)
    public void allVanillaWoodCutsHaveMatchingPhysicalRecessesAndIntactEndsOnEveryAxis(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 1, 1));
        JsonObject variants = resource("blockstates/gnawed_log.json").getAsJsonObject("variants");
        context.assertTrue(
                variants.size() == 192,
                "All eight woods, four cuts, two fragment states and three axes retain a real model entry");
        int checked = 0;
        for (var wood : GnawedLogBlock.Wood.values())
            for (boolean fragment : new boolean[] {false, true}) {
                double previousVolume = 2;
                for (int stage = 1; stage <= 4; stage++) {
                    String name = "gnawed_" + wood.asString() + "_" + stage + "_" + (fragment ? 1 : 0);
                    JsonObject model = resource("models/block/" + name + ".json");
                    context.assertTrue(
                            model.get("parent").getAsString().equals("minecraft:block/" + wood.asString() + "_log"),
                            "Intact material inherits the exact wood's vanilla log model");
                    JsonObject textures = model.getAsJsonObject("textures");
                    context.assertTrue(
                            textures.size() == 2
                                    && textures.get("core")
                                            .getAsString()
                                            .equals("minecraft:block/stripped_" + wood.asString() + "_log")
                                    && textures.get("cut_end")
                                            .getAsString()
                                            .equals("minecraft:block/stripped_" + wood.asString() + "_log_top"),
                            "Only exposed cut surfaces override textures, using the same vanilla wood");
                    context.assertTrue(
                            resource("models/item/gnawed/" + wood.asString() + "_" + stage + ".json")
                                    .get("parent")
                                    .getAsString()
                                    .equals("riversandroots:block/gnawed_" + wood.asString() + "_" + stage + "_0"),
                            "Every Creative icon displays its real cut, including the deepest fourth gnaw");
                    for (Direction.Axis axis : Direction.Axis.values()) {
                        var state = BeaverContent.GNAWED_LOG
                                .getDefaultState()
                                .with(GnawedLogBlock.WOOD, wood)
                                .with(GnawedLogBlock.STAGE, stage)
                                .with(GnawedLogBlock.FRAGMENT, fragment)
                                .with(GnawedLogBlock.AXIS, axis);
                        VoxelShape collision = state.getCollisionShape(world, pos, ShapeContext.absent());
                        VoxelShape renderedSolids = modelSolids(model, axis);
                        context.assertFalse(
                                VoxelShapes.matchesAnywhere(collision, renderedSolids, BooleanBiFunction.NOT_SAME),
                                "Actual collision exactly matches the positive-volume model elements: " + name
                                        + " axis=" + axis);
                        context.assertFalse(
                                VoxelShapes.matchesAnywhere(
                                        state.getOutlineShape(world, pos), renderedSolids, BooleanBiFunction.NOT_SAME),
                                "Selecting the block uses the real recess rather than a full-cube outline");
                        context.assertFalse(
                                state.isOpaqueFullCube(world, pos),
                                "The recessed ring cannot cull neighboring faces as a solid cube");
                        context.assertTrue(
                                occupied(collision, rotate(axis, .5, .01, .5))
                                        && occupied(collision, rotate(axis, .5, .99, .5)),
                                "Both original full-width log ends remain physically capped on their pillar axis");
                        for (double[] point :
                                new double[][] {{.02, .5, .5}, {.98, .5, .5}, {.5, .5, .02}, {.5, .5, .98}})
                            context.assertFalse(
                                    occupied(collision, rotate(axis, point[0], point[1], point[2])),
                                    "The visible middle has a real indent on every side: " + name + " axis=" + axis);
                        context.assertTrue(
                                occupied(collision, rotate(axis, .5, .5, .5)),
                                "A connected central core remains until the fifth gnaw");
                        String key = "axis=" + axis.asString() + ",fragment=" + fragment + ",gnaw=" + stage + ",wood="
                                + wood.asString();
                        JsonObject variant = variants.getAsJsonObject(key);
                        context.assertTrue(
                                variant != null
                                        && variant.get("model").getAsString().equals("riversandroots:block/" + name),
                                "The saved state selects its matching wood/cut/fragment model");
                        context.assertTrue(
                                number(variant, "x") == (axis == Direction.Axis.Y ? 0 : 90)
                                        && number(variant, "y") == (axis == Direction.Axis.X ? 90 : 0),
                                "The model rotation follows the actual pillar axis");
                        if (axis == Direction.Axis.Y) {
                            double volume = collision.getBoundingBoxes().stream()
                                    .mapToDouble(b -> b.getLengthX() * b.getLengthY() * b.getLengthZ())
                                    .sum();
                            context.assertTrue(volume < previousVolume, "Each actual gnaw removes additional volume");
                            previousVolume = volume;
                        }
                        checked++;
                    }
                }
            }
        context.assertTrue(
                checked == 192, "The actual block shapes and model resources were compared for every saved variant");
        System.out.println(
                "RR_GNAWED_GEOMETRY_PASS woods=8 stages=4 axes=3 states=192 collisionMatchesModels=true recessedAllSides=true vanillaParents=true intactEnds=true");
        context.complete();
    }

    private static JsonObject resource(String name) {
        var stream =
                GnawedLogGeometryGameTests.class.getClassLoader().getResourceAsStream("assets/riversandroots/" + name);
        if (stream == null) throw new AssertionError("Missing production model resource " + name);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (Exception failure) {
            throw new AssertionError("Cannot read production model " + name, failure);
        }
    }

    private static int number(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsInt() : 0;
    }

    private static double[] point(JsonArray a) {
        return new double[] {
            a.get(0).getAsDouble() / 16, a.get(1).getAsDouble() / 16, a.get(2).getAsDouble() / 16
        };
    }

    private static double[] rotate(Direction.Axis axis, double x, double y, double z) {
        // Native blockstate model rotations are negative X/Y quaternion turns.
        return switch (axis) {
            case Y -> new double[] {x, y, z};
            case X -> new double[] {y, z, x};
            case Z -> new double[] {x, z, 1 - y};
        };
    }

    private static VoxelShape modelSolids(JsonObject model, Direction.Axis axis) {
        VoxelShape result = VoxelShapes.empty();
        for (var value : model.getAsJsonArray("elements")) {
            var part = value.getAsJsonObject();
            double[] lo = point(part.getAsJsonArray("from")), hi = point(part.getAsJsonArray("to"));
            if (lo[0] == hi[0] || lo[1] == hi[1] || lo[2] == hi[2]) continue;
            double[] a = rotate(axis, lo[0], lo[1], lo[2]), b = rotate(axis, hi[0], hi[1], hi[2]);
            result = VoxelShapes.union(
                    result,
                    VoxelShapes.cuboid(
                            Math.min(a[0], b[0]),
                            Math.min(a[1], b[1]),
                            Math.min(a[2], b[2]),
                            Math.max(a[0], b[0]),
                            Math.max(a[1], b[1]),
                            Math.max(a[2], b[2])));
        }
        return result.simplify();
    }

    private static boolean occupied(VoxelShape shape, double[] p) {
        return VoxelShapes.matchesAnywhere(
                shape,
                VoxelShapes.cuboid(p[0] - .0001, p[1] - .0001, p[2] - .0001, p[0] + .0001, p[1] + .0001, p[2] + .0001),
                BooleanBiFunction.AND);
    }
}
