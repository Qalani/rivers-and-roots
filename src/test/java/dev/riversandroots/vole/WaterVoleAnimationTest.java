package dev.riversandroots.vole;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WaterVoleAnimationTest {
    @Test
    void sittingAndStandingHaveContinuousEndpoints() {
        assertEquals(
                0,
                WaterVoleAnimation.weights(WaterVoleEntity.NIBBLING, WaterVoleEntity.CARRYING, 0)
                        .sitting());
        assertEquals(
                .5F,
                WaterVoleAnimation.weights(WaterVoleEntity.NIBBLING, WaterVoleEntity.CARRYING, 4)
                        .sitting());
        assertEquals(
                1,
                WaterVoleAnimation.weights(WaterVoleEntity.NIBBLING, WaterVoleEntity.CARRYING, 8)
                        .sitting());
        assertEquals(
                1,
                WaterVoleAnimation.weights(WaterVoleEntity.SCURRYING, WaterVoleEntity.NIBBLING, 0)
                        .sitting());
    }

    @Test
    void peekingToHidingCrossfadesWithoutOvershoot() {
        for (float time : new float[] {0, 1.5F, 4, 6.5F, 8, 100}) {
            var weights = WaterVoleAnimation.weights(WaterVoleEntity.HIDING, WaterVoleEntity.PEEKING, time);
            assertEquals(1, weights.hiding() + weights.peeking(), .00001F);
            assertTrue(weights.hiding() >= 0 && weights.hiding() <= 1);
            assertEquals(0, weights.sitting());
        }
    }

    @Test
    void badAndLateNetworkClocksRemainFinite() {
        for (float time :
                new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MAX_VALUE, -10}) {
            var weights = WaterVoleAnimation.weights(WaterVoleEntity.NIBBLING, WaterVoleEntity.IDLE, time);
            assertTrue(Float.isFinite(weights.sitting()));
            assertTrue(weights.sitting() >= 0 && weights.sitting() <= 1);
        }
    }

    @Test
    void unchangedActivityDoesNotRestartPose() {
        for (float time : new float[] {0, 2, 8, 1000})
            assertEquals(
                    1,
                    WaterVoleAnimation.weights(WaterVoleEntity.NIBBLING, WaterVoleEntity.NIBBLING, time)
                            .sitting());
    }
}
