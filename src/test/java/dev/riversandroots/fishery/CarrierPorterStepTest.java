package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

/** The walking curve a Carrier's Hut Cogling follows across one footpath step. */
class CarrierPorterStepTest {
    /** Dockhand half-width: the entity is 0.30 blocks wide. */
    private static final double HALF_WIDTH = .15;

    @Test
    void levelStepsStayLevel() {
        for (double t = 0; t <= 1; t += .05) assertEquals(64, CarrierPorter.height(64, 64, t), 1e-9);
    }

    @Test
    void stepsStartAndEndOnTheirFloors() {
        assertEquals(64, CarrierPorter.height(64, 65, 0), 1e-9);
        assertEquals(65, CarrierPorter.height(64, 65, 1), 1e-9);
        assertEquals(65, CarrierPorter.height(65, 64, 0), 1e-9);
        assertEquals(64, CarrierPorter.height(65, 64, 1), 1e-9);
    }

    @Test
    void aStepUpIsClimbedBeforeTheBodyReachesTheHigherBlock() {
        // Walking +X from the cell at x 0 to the raised cell at x 1: the body's front edge is 0.5 + t + 0.15.
        for (double t = 0; t <= 1.0001; t += .01) {
            double front = .5 + t + HALF_WIDTH;
            if (front > 1) assertTrue(CarrierPorter.height(64, 65, t) >= 65 - 1e-9, "Clipped the step at t=" + t);
        }
    }

    @Test
    void aStepDownWaitsUntilTheBodyHasLeftTheHigherBlock() {
        // Walking +X off the raised cell at x 0 onto the lower cell at x 1: the back edge is 0.5 + t - 0.15.
        for (double t = 0; t <= 1.0001; t += .01) {
            double back = .5 + t - HALF_WIDTH;
            if (back < 1) assertTrue(CarrierPorter.height(65, 64, t) >= 65 - 1e-9, "Clipped the ledge at t=" + t);
        }
    }

    @Test
    void heightNeverDipsBelowTheLowerFloorOrOvershootsAHop() {
        for (double t = 0; t <= 1; t += .01) {
            double up = CarrierPorter.height(64, 65, t), down = CarrierPorter.height(65, 64, t);
            assertTrue(up >= 64 && up <= 65.12 + 1e-9);
            assertTrue(down >= 64 && down <= 65.12 + 1e-9);
        }
    }

    @Test
    void pointsRunCentreToCentreWithEachCoglingInItsOwnLane() {
        BlockPos from = new BlockPos(10, 64, 20), to = new BlockPos(11, 64, 20);
        Vec3d start = CarrierPorter.point(from, to, 64, 64, 0, 1), end = CarrierPorter.point(from, to, 64, 64, 1, 1);
        assertEquals(new Vec3d(10.5, 64, 20.5), start);
        assertEquals(new Vec3d(11.5, 64, 20.5), end);
        double left = CarrierPorter.point(from, to, 64, 64, .5, 0).z,
                right = CarrierPorter.point(from, to, 64, 64, .5, 2).z;
        assertEquals(.34, Math.abs(right - left), 1e-9);
        assertTrue(Math.abs(left - 20.5) < .5 && Math.abs(right - 20.5) < .5, "Every lane stays inside the path cell");
    }
}
