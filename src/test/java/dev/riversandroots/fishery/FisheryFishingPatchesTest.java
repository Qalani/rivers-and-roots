package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

final class FisheryFishingPatchesTest {
    private record River(Map<Long, RiverSection.WaterCell> water, List<BlockPos> reachable, BlockPos launch) {}

    private static long key(BlockPos p) {
        return ((long) p.getX() << 32) ^ (p.getZ() & 0xffffffffL);
    }

    private static River river(boolean rich) {
        Map<Long, RiverSection.WaterCell> water = new LinkedHashMap<>();
        List<BlockPos> reachable = new ArrayList<>();
        for (int x = 0; x <= 98; x++)
            for (int z = 0; z < 7; z++) {
                boolean pocket = Math.abs(x - 20) <= 4 || Math.abs(x - 49) <= 4 || Math.abs(x - 78) <= 4;
                BlockPos pos = new BlockPos(x, 63, z);
                int depth = rich && pocket ? (z <= 2 ? 1 : 3) : 1,
                        mask = rich && pocket ? RiverSection.REEDS | RiverSection.AQUATIC | RiverSection.WOODY : 0;
                water.put(
                        key(pos),
                        new RiverSection.WaterCell(
                                pos,
                                x + Math.abs(z - 3),
                                depth,
                                true,
                                mask,
                                rich && pocket && z >= 4,
                                0,
                                rich && pocket && z <= 2));
                reachable.add(pos);
            }
        return new River(water, reachable, new BlockPos(0, 63, 3));
    }

    @Test
    void anAdequateBasinProducesSeveralSeparatedReachablePatches() {
        River r = river(true);
        var patches = FisheryFishingPatches.find(r.water, r.reachable, r.launch);
        assertTrue(patches.size() >= 3 && patches.size() <= 6, "A broad real-sized reach needs several destinations");
        for (var p : patches) {
            assertTrue(r.reachable.contains(p.pos()));
            assertTrue(p.multiplierPermille() >= 1250 && p.multiplierPermille() <= 1500);
        }
        for (int i = 0; i < patches.size(); i++)
            for (int j = i + 1; j < patches.size(); j++)
                assertTrue(
                        patches.get(i).pos().getSquaredDistance(patches.get(j).pos()) >= 64,
                        "Habitat sites cannot collapse into one cluster");
    }

    @Test
    void theSameAssessedTerrainDoesNotChangeWhenGraphIterationOrderChanges() {
        River r = river(true);
        var expected = FisheryFishingPatches.find(r.water, r.reachable, r.launch);
        var reverse = new ArrayList<>(r.reachable);
        Collections.reverse(reverse);
        var water = new LinkedHashMap<Long, RiverSection.WaterCell>();
        reverse.forEach(p -> water.put(key(p), r.water.get(key(p))));
        assertEquals(expected, FisheryFishingPatches.find(water, reverse, r.launch));
    }

    @Test
    void depthMosaicsAndPlantedShelterIncreaseModeledAbundanceWithoutFishEntities() {
        River rich = river(true), bare = river(false);
        var strong = FisheryFishingPatches.find(rich.water, rich.reachable, rich.launch);
        var weak = FisheryFishingPatches.find(bare.water, bare.reachable, bare.launch);
        assertTrue(strong.stream()
                        .mapToInt(FisheryFishingPatches.Patch::score)
                        .max()
                        .orElse(0)
                > weak.stream()
                        .mapToInt(FisheryFishingPatches.Patch::score)
                        .max()
                        .orElse(0));
        assertTrue(strong.stream().anyMatch(p -> Math.abs(p.pos().getX() - 20) <= 5));
        assertTrue(strong.stream().anyMatch(p -> Math.abs(p.pos().getX() - 78) <= 5));
    }

    @Test
    void unreachableOrOtherHeightWaterNeverBecomesADispatchDestination() {
        River r = river(true);
        var accessible = r.reachable.stream().filter(p -> p.getX() < 40).toList();
        var patches = FisheryFishingPatches.find(r.water, accessible, r.launch);
        assertFalse(patches.isEmpty());
        assertTrue(patches.stream().allMatch(p -> p.pos().getX() < 40 && accessible.contains(p.pos())));
        assertTrue(FisheryFishingPatches.find(
                        r.water, accessible.stream().map(BlockPos::up).toList(), r.launch)
                .isEmpty());
    }

    @Test
    void onlyEndpointsInsideTheCorrectPatchReceiveTheModestBonus() {
        var patch = new FisheryFishingPatches.Patch(new BlockPos(15, 63, 5), 85, 4, 1437);
        var patches = List.of(patch);
        assertEquals(1437, FisheryFishingPatches.bonusForDestination(patches, patch.pos()));
        assertEquals(
                1437,
                FisheryFishingPatches.bonusForDestination(patches, patch.pos().east(4)));
        assertEquals(
                1000,
                FisheryFishingPatches.bonusForDestination(patches, patch.pos().east(5)));
        assertEquals(
                1000,
                FisheryFishingPatches.bonusForDestination(patches, patch.pos().up()));
        assertEquals(1000, FisheryFishingPatches.bonusForDestination(List.of(), patch.pos()));
    }

    @Test
    void tinyOrOversizedUntrustedInputsCannotInventSixFishingHotspots() {
        River r = river(true);
        assertTrue(FisheryFishingPatches.find(r.water, r.reachable.subList(0, 4), r.launch)
                .isEmpty());
        assertTrue(FisheryFishingPatches.find(
                        r.water,
                        Collections.nCopies(FisheryFishingPatches.MAX_REACHABLE_COLUMNS + 1, r.launch),
                        r.launch)
                .isEmpty());
    }
}
