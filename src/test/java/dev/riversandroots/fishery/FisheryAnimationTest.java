package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

final class FisheryAnimationTest {
    private static final List<BlockPos> BEND = List.of(
            new BlockPos(0, 63, 0),
            new BlockPos(0, 63, 1),
            new BlockPos(0, 63, 2),
            new BlockPos(1, 63, 2),
            new BlockPos(2, 63, 2),
            new BlockPos(3, 63, 2));

    @Test
    void allFourBoatsFollowWaterInsteadOfCuttingAcrossTheBank() {
        for (int boat = 0; boat < 4; boat++)
            for (int t = 0; t <= 600; t++) {
                var p = FisheryAnimation.pose(BEND, t, boat, 4).position();
                assertTrue(BEND.stream()
                        .anyMatch(
                                b -> p.x >= b.getX() && p.x <= b.getX() + 1 && p.z >= b.getZ() && p.z <= b.getZ() + 1));
                assertTrue(p.y > 63.88 && p.y < 63.94);
            }
    }

    @Test
    void castsAndReturnsBeforeSharedHarvestCommit() {
        for (int boat = 0; boat < 4; boat++) {
            var start = FisheryAnimation.pose(BEND, 0, boat, 4);
            var cast = FisheryAnimation.pose(BEND, 300, boat, 4);
            var end = FisheryAnimation.pose(BEND, 599, boat, 4);
            assertEquals(.5, start.position().x);
            assertEquals(.5, start.position().z);
            assertTrue(cast.fishing());
            assertTrue(cast.rodAngle() > 60);
            assertFalse(cast.returning());
            assertTrue(end.returning());
            assertEquals(1, end.dockProgress());
            assertEquals(.5, end.position().x);
            assertEquals(.5, end.position().z);
            assertEquals(0, end.catchLift());
        }
    }

    @Test
    void helpersAreSpreadAlongTheChannelAtTheirFishingStations() {
        for (int a = 0; a < 4; a++)
            for (int b = a + 1; b < 4; b++)
                assertTrue(FisheryAnimation.pose(BEND, 300, a, 4)
                                .position()
                                .distanceTo(
                                        FisheryAnimation.pose(BEND, 300, b, 4).position())
                        > .55);
    }

    @Test
    void invalidTimeCannotProduceNonfiniteTransforms() {
        for (float t : new float[] {Float.NaN, Float.POSITIVE_INFINITY, -1000, 100000}) {
            var pose = FisheryAnimation.pose(BEND, t, 99, 4);
            assertTrue(Double.isFinite(pose.position().x) && Float.isFinite(pose.yaw()));
        }
    }
}
