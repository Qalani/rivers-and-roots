package dev.riversandroots.beaver.engineering;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

class BeaverPondShapeTest {
    @Test
    void phaseStaysInItsOriginalRange() {
        for (int x = -500; x <= 500; x += 37)
            for (int z = -500; z <= 500; z += 41) {
                double phase = BeaverPondPlanner.shapePhase(new BlockPos(x, 62, z));
                assertTrue(phase >= 0 && phase < 8, "phase " + phase + " at " + x + ", " + z);
            }
    }

    @Test
    void pondsAtOneHeightGetDifferentOutlines() {
        Set<Double> phases = new HashSet<>();
        for (int i = 0; i < 64; i++) phases.add(BeaverPondPlanner.shapePhase(new BlockPos(i * 97, 62, i * -53)));
        assertTrue(phases.size() > 40, "64 sites at one height share only " + phases.size() + " outlines");
    }

    @Test
    void outlineDependsOnPositionNotHeight() {
        assertEquals(
                BeaverPondPlanner.shapePhase(new BlockPos(120, 40, -300)),
                BeaverPondPlanner.shapePhase(new BlockPos(120, 90, -300)));
    }
}
