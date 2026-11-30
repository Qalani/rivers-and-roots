package dev.riversandroots.beaver.engineering;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Whole planned footprints and profiles, beyond the appearance of a single block mesh. */
public final class BeaverOrganicDamGameTests implements FabricGameTest {
    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_organic_dam",
            skyAccess = true,
            tickLimit = 200)
    public void theActualDamBowsInPlanTapersInSectionAndKeepsItsThreeLayerPassage(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_746_000, 64, 4_746_000);
        BeaverPoolRiseGameTests.prepare(world, anchor, 5, 4, false);
        var colony = BeaverPoolRiseGameTests.plan(context, world, anchor, Direction.NORTH);
        Map<Long, BlockState> finalWork = finalWork(colony);
        Map<Integer, Integer> front = new HashMap<>(), back = new HashMap<>(), crest = new HashMap<>();
        Set<Integer> openingAcross = new HashSet<>(), openingY = new HashSet<>();
        int lower = 0, upper = 0;
        for (var entry : finalWork.entrySet()) {
            BlockPos p = BlockPos.fromLong(entry.getKey());
            int s = across(colony, p), t = along(colony, p);
            if (Math.abs(s) > 6 || t < -3 || t > 5 || !BeaverDamLayout.structural(entry.getValue())) continue;
            if (entry.getValue().isOf(BeaverStructures.DAM_OPENING) && t >= -1 && t <= 1) {
                openingAcross.add(s);
                openingY.add(p.getY());
            }
            if (p.getY() == anchor.getY() - 2) {
                lower++;
                front.merge(s, t, Math::min);
                back.merge(s, t, Math::max);
            }
            if (p.getY() == colony.surfaceY) upper++;
            crest.merge(s, p.getY(), Math::max);
        }
        context.assertTrue(
                openingAcross.size() == 3 && openingY.size() == 2,
                "The wide river retains its one genuine three-by-two submerged aperture");
        int left = openingAcross.stream().mapToInt(Integer::intValue).min().orElseThrow();
        int bottom = openingY.stream().mapToInt(Integer::intValue).min().orElseThrow();
        var aperture = new BeaverDamLayout.Aperture(left, bottom, 3, 2);
        for (int s = left; s < left + 3; s++)
            for (int y = bottom; y < bottom + 2; y++)
                for (int t = -1; t <= 1; t++) {
                    BlockPos p = BeaverDamLayout.position(anchor, colony.upstream, s, t, y);
                    context.assertTrue(
                            BeaverDamLayout.openingState(colony.upstream, aperture, s, y)
                                    .equals(finalWork.get(p.asLong())),
                            "Every layer carries the same correctly framed opening; no bowed layer plugs the swim tunnel: "
                                    + p);
                }
        for (int s = left; s < left + 3; s++)
            for (int y = bottom; y < bottom + 2; y++)
                for (int t : new int[] {-2, 2}) {
                    BlockPos p = BeaverDamLayout.position(anchor, colony.upstream, s, t, y);
                    context.assertTrue(
                            !finalWork.containsKey(p.asLong()),
                            "The actual toe footprint leaves both mouths clear of added timbers");
                }
        context.assertTrue(
                new HashSet<>(front.values()).size() > 1 && new HashSet<>(back.values()).size() > 1,
                "The real block footprints have differing upstream and downstream outlines, rather than two straight rectangular faces");
        context.assertTrue(
                lower > upper, "The real lower dam spreads into supported buttresses wider than the upper course");
        context.assertTrue(
                new HashSet<>(crest.values()).size() > 1
                        && crest.values().stream().allMatch(y -> y >= colony.surfaceY),
                "The required crest stays sealed while added upper timbers vary its skyline");
        int farSide = 6;
        int shift = BeaverDamShape.coreShift(aperture, farSide);
        context.assertTrue(
                shift > 0
                        && finalWork.containsKey(
                                BeaverDamLayout.position(anchor, colony.upstream, farSide, shift + 1, colony.surfaceY)
                                        .asLong()),
                "The outer main dam courses themselves curve upstream, independent of cosmetic surface logs");
        assertOriginalMudLimits(context, world, colony);
        emitLayout(colony, finalWork, 5, -4);
        BeaverPoolRiseGameTests.build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        BeaverPoolRiseGameTests.finishFill(context, world, BeaverEngineering.state(world), colony, 19);
        BeaverPoolRiseGameTests.assertFilled(context, world, colony);
        System.out.println(
                "RR_BEAVER_ORGANIC_DAM_PASS curvedCore=true variedBothFaces=true taperedToes=true variedCrest=true continuous3x2Tunnel=true actualFill=true");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_organic_retaining_banks",
            skyAccess = true,
            tickLimit = 200)
    public void retainingBanksHaveIrregularOutlinesAndSteppedSupportedProfiles(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_748_000, 64, 4_748_000);
        BeaverPoolRiseGameTests.prepare(world, anchor, 2, 1, false);
        var colony = BeaverPoolRiseGameTests.plan(context, world, anchor, Direction.SOUTH);
        Map<Long, BlockState> finalWork = finalWork(colony);
        Map<Integer, Integer> outerByRow = new HashMap<>();
        Set<Integer> bankHeights = new HashSet<>();
        Map<Long, Integer> columnHeights = new HashMap<>();
        for (var entry : finalWork.entrySet()) {
            BlockPos p = BlockPos.fromLong(entry.getKey());
            int s = across(colony, p), t = along(colony, p);
            if (t < 7 || t > 19 || s <= 2 || s > 12 || !BeaverDamLayout.retainsWater(entry.getValue())) continue;
            if (p.getY() == colony.surfaceY) outerByRow.merge(t, s, Math::max);
            long column = ((long) p.getX() << 32) ^ (p.getZ() & 0xffffffffL);
            columnHeights.merge(column, p.getY(), Math::max);
        }
        bankHeights.addAll(columnHeights.values());
        context.assertTrue(
                outerByRow.size() >= 5 && new HashSet<>(outerByRow.values()).size() > 1,
                "A straight natural channel gains an actually varied retaining outline along its length");
        context.assertTrue(
                bankHeights.size() > 1 && bankHeights.stream().anyMatch(y -> y > colony.surfaceY),
                "The retaining mass has sloped shoulders and uneven upper knots, with no notch below its functional seal");
        assertOriginalMudLimits(context, world, colony);
        // Replanning an untouched site must not jitter the contour between survey and live build.
        var repeat = BeaverPoolRiseGameTests.plan(context, world, anchor, Direction.SOUTH);
        context.assertTrue(
                finalWork.equals(finalWork(repeat)) && colony.fill.equals(repeat.fill),
                "Coordinate-stable geometry gives the same bank silhouette and pool in preview and construction");
        BeaverPoolRiseGameTests.build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        BeaverPoolRiseGameTests.finishFill(context, world, BeaverEngineering.state(world), colony, 23);
        BeaverPoolRiseGameTests.assertFilled(context, world, colony);
        System.out.println(
                "RR_BEAVER_ORGANIC_BANK_PASS variedFootprint=true variedHeight=true immutableShoreMudPolicy=true stableReplan=true actualFill=true");
        context.complete();
    }

    private static void assertOriginalMudLimits(
            TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        var shore = BeaverBankMaterials.liveSurvey(world, colony.anchor.getY());
        for (var work : colony.work)
            if (work.state().isOf(BeaverStructures.REINFORCED_MUD))
                context.assertTrue(
                        BeaverBankMaterials.allowsMud(
                                work.pos().getX(), work.pos().getZ(), shore),
                        "Organic shoulders still obey the original two-block shore distance and two-block water-depth limits");
    }

    private static Map<Long, BlockState> finalWork(BeaverEngineeringState.Colony colony) {
        Map<Long, BlockState> result = new LinkedHashMap<>();
        for (var work : colony.work) result.put(work.pos().asLong(), work.state());
        return result;
    }

    private static int along(BeaverEngineeringState.Colony c, BlockPos p) {
        return (p.getX() - c.anchor.getX()) * c.upstream.getOffsetX()
                + (p.getZ() - c.anchor.getZ()) * c.upstream.getOffsetZ();
    }

    private static int across(BeaverEngineeringState.Colony c, BlockPos p) {
        Direction cross = c.upstream.rotateYClockwise();
        return (p.getX() - c.anchor.getX()) * cross.getOffsetX() + (p.getZ() - c.anchor.getZ()) * cross.getOffsetZ();
    }

    private static JsonArray position(BlockPos p, BlockPos anchor) {
        JsonArray result = new JsonArray();
        result.add(p.getX() - anchor.getX());
        result.add(p.getY() - anchor.getY());
        result.add(p.getZ() - anchor.getZ());
        return result;
    }

    private static void emitLayout(
            BeaverEngineeringState.Colony colony, Map<Long, BlockState> blocks, int halfWidth, int bed) {
        JsonObject result = new JsonObject();
        result.add("anchor", position(colony.anchor, colony.anchor));
        result.addProperty("upstream", colony.upstream.asString());
        result.addProperty("originalWaterY", 0);
        result.addProperty("waterY", colony.surfaceY - colony.anchor.getY());
        result.addProperty("riverHalfWidth", halfWidth);
        result.addProperty("riverBedY", bed);
        result.addProperty("bankY", 0);
        JsonArray placed = new JsonArray();
        for (var entry : blocks.entrySet()) {
            JsonObject block = new JsonObject();
            block.add("pos", position(BlockPos.fromLong(entry.getKey()), colony.anchor));
            block.addProperty(
                    "block", Registries.BLOCK.getId(entry.getValue().getBlock()).toString());
            JsonObject properties = new JsonObject();
            entry.getValue()
                    .getEntries()
                    .forEach((property, value) -> properties.addProperty(
                            property.getName(), value.toString().toLowerCase(java.util.Locale.ROOT)));
            block.add("properties", properties);
            placed.add(block);
        }
        result.add("blocks", placed);
        JsonArray fill = new JsonArray();
        for (long value : colony.fill) fill.add(position(BlockPos.fromLong(value), colony.anchor));
        result.add("fill", fill);
        System.out.println("RR_BEAVER_ORGANIC_LAYOUT_JSON " + result);
    }
}
