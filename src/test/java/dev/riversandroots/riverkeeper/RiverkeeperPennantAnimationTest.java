package dev.riversandroots.riverkeeper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

final class RiverkeeperPennantAnimationTest {
    @Test
    void neighbouringCrewsHaveDifferentContinuousFlutterWhileCruisingOrMoored() {
        var variations = new HashSet<RiverkeeperPennantAnimation.Pose>();
        for (int boat = 0; boat < 5; boat++) {
            long identity = 9123L + boat * 1381;
            variations.add(RiverkeeperPennantAnimation.pose(123.5F, identity, true));
            for (boolean cruising : new boolean[] {false, true}) {
                boolean moved = false;
                var previous = RiverkeeperPennantAnimation.pose(0, identity, cruising);
                for (float tick = .25F; tick < 400; tick += .25F) {
                    var pose = RiverkeeperPennantAnimation.pose(tick, identity, cruising);
                    assertTrue(
                            Float.isFinite(pose.root()) && Float.isFinite(pose.middle()) && Float.isFinite(pose.tip()));
                    assertTrue(
                            Math.abs(pose.root() - 4) <= 3.001
                                    && Math.abs(pose.middle()) <= 6.001
                                    && Math.abs(pose.tip()) <= 10.001,
                            "Cloth joints stay within their small, clear aft sweep");
                    assertTrue(
                            Math.abs(pose.root() - previous.root()) < .1
                                    && Math.abs(pose.middle() - previous.middle()) < .2
                                    && Math.abs(pose.tip() - previous.tip()) < .3,
                            "Subtick sampling stays smooth without server animation clocks");
                    moved |= Math.abs(pose.tip() - previous.tip()) > .01;
                    previous = pose;
                }
                assertTrue(moved, "Pennants flutter gently even while their boats are moored");
            }
        }
        assertEquals(5, variations.size(), "Adjacent boats do not share an identical flag animation phase");
    }

    @Test
    void malformedRenderTimeCannotIntroduceNonfiniteGeometry() {
        var baseline = RiverkeeperPennantAnimation.pose(0, 41L, false);
        assertEquals(baseline, RiverkeeperPennantAnimation.pose(Float.NaN, 41L, false));
        assertEquals(baseline, RiverkeeperPennantAnimation.pose(Float.POSITIVE_INFINITY, 41L, false));
    }
}
