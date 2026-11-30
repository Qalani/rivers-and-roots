package dev.riversandroots.restoration;

import static dev.riversandroots.restoration.SurveyCameraControls.Key.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Exercises the same camera-input implementation used by the table and the transport hub. */
final class SurveyCameraControlsTest {
    private static final class View implements SurveyCameraControls.View {
        final SurveyCameraRig rig = new SurveyCameraRig(new SurveyCameraRig.Bounds(-500, 500, -500, 500, 64));
        float displayedYaw = 35, displayedPitch = 58;
        int homes;

        @Override
        public SurveyCameraRig rig() {
            return rig;
        }

        @Override
        public void pan(double forward, double right) {
            rig.pan(forward, right, displayedYaw);
        }

        @Override
        public void grab(double x, double y, double height) {
            rig.grab(x, y, height, displayedYaw, displayedPitch);
        }

        @Override
        public void home() {
            homes++;
            rig.home();
        }

        double distance() {
            return Math.hypot(rig.focusX(), rig.focusZ());
        }
    }

    @Test
    void motionAliasesShareSpeedAndDiagonalMovementCannotOutrunStraightMovement() {
        var straight = new View();
        var diagonal = new View();
        var arrows = new View();
        var a = new SurveyCameraControls();
        var b = new SurveyCameraControls();
        var c = new SurveyCameraControls();
        a.keyPressed(W, straight);
        b.keyPressed(W, diagonal);
        b.keyPressed(D, diagonal);
        c.keyPressed(UP, arrows);
        a.tick(straight, true);
        b.tick(diagonal, true);
        c.tick(arrows, true);
        assertEquals(straight.distance(), diagonal.distance(), 1e-9);
        assertEquals(straight.rig.focusX(), arrows.rig.focusX(), 1e-9);
        assertEquals(straight.rig.focusZ(), arrows.rig.focusZ(), 1e-9);
        var fast = new View();
        var d = new SurveyCameraControls();
        d.keyPressed(W, fast);
        d.keyPressed(RIGHT_SHIFT, fast);
        d.tick(fast, true);
        assertEquals(straight.distance() * 1.8, fast.distance(), 1e-9);
        // Holding two aliases or receiving key repeat does not double movement.
        var repeated = new View();
        var e = new SurveyCameraControls();
        e.keyPressed(W, repeated);
        e.keyPressed(W, repeated);
        e.keyPressed(UP, repeated);
        e.tick(repeated, true);
        assertEquals(straight.distance(), repeated.distance(), 1e-9);
    }

    @Test
    void bothHomeKeysRestoreBirdsEyeAndTiltToggleReturnsToTheSameFocus() {
        var view = new View();
        var controls = new SurveyCameraControls();
        controls.keyPressed(T, view);
        assertEquals(58, view.rig.pitch());
        double x = view.rig.focusX(), z = view.rig.focusZ();
        controls.keyPressed(T, view);
        assertEquals(90, view.rig.pitch());
        assertEquals(x, view.rig.focusX());
        assertEquals(z, view.rig.focusZ());
        for (var key : new SurveyCameraControls.Key[] {H, HOME}) {
            view.rig.focus(90, -70);
            view.rig.rotate(58);
            view.rig.tilt(-40);
            view.rig.zoom(3);
            controls.keyPressed(key, view);
            assertEquals(90, view.rig.pitch());
            assertEquals(0, view.rig.focusX());
            assertEquals(0, view.rig.focusZ());
            assertEquals(0, view.rig.pose().yaw());
        }
        assertEquals(2, view.homes);
    }

    @Test
    void rightDragChangesYawAndTiltWhileLeftAndMiddleDragGrabTheSameTerrain() {
        var orbit = new View();
        var controls = new SurveyCameraControls();
        controls.beginDrag(1, 50, 50);
        assertTrue(controls.drag(orbit, 1, 30, -60, 480));
        assertEquals(72, orbit.rig.pitch(), 1e-9);
        assertNotEquals(0, orbit.rig.pose().yaw());
        assertEquals(0, orbit.rig.focusX());
        assertEquals(0, orbit.rig.focusZ());
        assertFalse(controls.release(1, 80, -10).click());
        var left = new View();
        var middle = new View();
        var a = new SurveyCameraControls();
        var b = new SurveyCameraControls();
        a.beginDrag(0, 50, 50);
        b.beginDrag(2, 50, 50);
        a.drag(left, 0, 12, 8, 480);
        b.drag(middle, 2, 12, 8, 480);
        assertTrue(left.distance() > 0);
        assertEquals(left.rig.focusX(), middle.rig.focusX(), 1e-9);
        assertEquals(left.rig.focusZ(), middle.rig.focusZ(), 1e-9);
    }

    @Test
    void keyboardKeypadAndMouseWheelUseTheSameZoomScale() {
        for (int direction : new int[] {-1, 1}) {
            var key = new View();
            var pad = new View();
            var wheel = new View();
            key.rig.zoom(3);
            pad.rig.zoom(3);
            wheel.rig.zoom(3);
            var a = new SurveyCameraControls();
            var b = new SurveyCameraControls();
            var c = new SurveyCameraControls();
            a.keyPressed(direction > 0 ? EQUAL : MINUS, key);
            b.keyPressed(direction > 0 ? KP_ADD : KP_SUBTRACT, pad);
            c.scroll(wheel, direction);
            assertEquals(key.rig.height(), pad.rig.height(), 1e-9);
            assertEquals(key.rig.height(), wheel.rig.height(), 1e-9);
        }
    }

    @Test
    void focusLossCancelsMotionBoostAndMouseGestureInsteadOfLeavingAStuckCamera() {
        var view = new View();
        var controls = new SurveyCameraControls();
        controls.keyPressed(W, view);
        controls.keyPressed(LEFT_SHIFT, view);
        controls.keyPressed(Q, view);
        controls.beginDrag(0, 10, 10);
        controls.tick(view, false);
        var before = view.rig.pose();
        controls.tick(view, true);
        assertEquals(before, view.rig.pose());
        assertFalse(controls.drag(view, 0, 20, 20, 480));
        assertFalse(controls.release(0, 10, 10).handled());
        assertFalse(controls.keyReleased(W));
        assertFalse(controls.keyPressed(null, view));
    }

    @Test
    void clickReleaseIsDistinctFromDraggingAndDoesNotStealAnotherMouseButton() {
        var view = new View();
        var controls = new SurveyCameraControls();
        assertTrue(controls.beginDrag(0, 30, 40));
        assertFalse(controls.release(1, 30, 40).handled());
        assertTrue(controls.release(0, 30, 40).click());
        controls.beginDrag(0, 30, 40);
        controls.drag(view, 0, 4, 0, 480);
        assertFalse(controls.release(0, 34, 40).click());
        controls.beginDrag(0, 30, 40);
        controls.drag(view, 0, 8, 0, 480);
        controls.drag(view, 0, -8, 0, 480);
        assertFalse(controls.release(0, 30, 40).click(), "Dragging out and back still must not activate a route line");
        controls.beginDrag(0, 30, 40);
        controls.clear();
        assertFalse(controls.release(0, 30, 40).handled());
        assertFalse(controls.beginDrag(3, 30, 40));
        assertFalse(controls.beginDrag(0, Double.NaN, 40));
    }
}
