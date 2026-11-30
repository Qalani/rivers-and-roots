package dev.riversandroots.restoration;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

final class SurveyCameraRigTest {
    private static SurveyCameraRig rig() {
        return new SurveyCameraRig(new SurveyCameraRig.Bounds(-30, 35, -8, 42, 64));
    }

    @Test
    void opensAboveTheReachLookingStraightDown() {
        var rig = rig();
        var pose = rig.pose();
        assertEquals(2.5, pose.x(), 1e-8);
        assertEquals(17, pose.z(), 1e-8);
        assertEquals(90, pose.pitch(), 1e-6);
        assertTrue(pose.y() > 85);
    }

    @Test
    void panningAndZoomStayWithinTheSurveyEnvelope() {
        var rig = rig();
        rig.pan(1e7, -1e7);
        rig.zoom(1e9);
        assertEquals(39, rig.focusX());
        assertEquals(46, rig.focusZ());
        assertEquals(SurveyCameraRig.MIN_HEIGHT, rig.height());
        rig.zoom(-1e9);
        rig.zoom(-1e9);
        assertEquals(SurveyCameraRig.MAX_HEIGHT, rig.height());
        rig.rotate(90);
        rig.pan(100, 0);
        assertEquals(-34, rig.focusX());
    }

    @Test
    void keyboardMovementMatchesMinecraftCameraImageAtEveryHeading() {
        var rig = new SurveyCameraRig(new SurveyCameraRig.Bounds(-1000, 1000, -1000, 1000, 64));
        for (double yaw : new double[] {-180, -135, -90, -45, 0, 45, 90, 135}) {
            for (double pitch : new double[] {45, 58, 90}) {
                // This is Camera.setRotation's exact quaternion convention from
                // pinned Minecraft 1.21.1, independent of the rig's pan formula.
                var rotation = new Quaterniond().rotationYXZ(Math.PI - Math.toRadians(yaw), -Math.toRadians(pitch), 0);
                var imageRight = new Vector3d(1, 0, 0).rotate(rotation);
                var imageUp = new Vector3d(0, 1, 0).rotate(rotation);
                for (int direction : new int[] {-1, 1}) {
                    rig.focus(0, 0);
                    rig.pan(0, direction * 5, yaw);
                    var movement = new Vector3d(rig.focusX(), 0, rig.focusZ());
                    assertEquals(direction * 5, movement.dot(imageRight), 1e-8, "A/D follow screen left/right");
                    assertEquals(0, movement.dot(imageUp), 1e-8);
                    rig.focus(0, 0);
                    rig.pan(direction * 5, 0, yaw);
                    movement.set(rig.focusX(), 0, rig.focusZ());
                    assertTrue(movement.dot(imageUp) * direction > 0, "W/S follow screen up/down");
                    assertEquals(0, movement.dot(imageRight), 1e-8);
                }
            }
        }
    }

    @Test
    void draggingGrabsTerrainAtRotatedAndTiltedHeadings() {
        var rig = new SurveyCameraRig(new SurveyCameraRig.Bounds(-1000, 1000, -1000, 1000, 64));
        for (double yaw : new double[] {-180, -135, -90, -45, 0, 45, 90, 135}) {
            for (double pitch : new double[] {45, 58, 90}) {
                var rotation = new Quaterniond().rotationYXZ(Math.PI - Math.toRadians(yaw), -Math.toRadians(pitch), 0);
                var imageRight = new Vector3d(1, 0, 0).rotate(rotation);
                var imageUp = new Vector3d(0, 1, 0).rotate(rotation);
                for (int direction : new int[] {-1, 1}) {
                    rig.focus(0, 0);
                    rig.grab(direction * 10, 0, 480, yaw, pitch);
                    var terrainMovement = new Vector3d(-rig.focusX(), 0, -rig.focusZ());
                    assertTrue(terrainMovement.dot(imageRight) * direction > 0, "Dragged terrain moves with mouse X");
                    assertEquals(0, terrainMovement.dot(imageUp), 1e-8);
                    rig.focus(0, 0);
                    rig.grab(0, direction * 10, 480, yaw, pitch);
                    terrainMovement.set(-rig.focusX(), 0, -rig.focusZ());
                    assertTrue(
                            terrainMovement.dot(imageUp) * direction < 0,
                            "Dragged terrain moves with downward mouse Y");
                    assertEquals(0, terrainMovement.dot(imageRight), 1e-8);
                }
            }
        }
    }

    @Test
    void rotatingTiltedCameraKeepsTheSameFocusAndBoundedEye() {
        var rig = rig();
        double x = rig.focusX(), z = rig.focusZ();
        rig.toggleTilt();
        for (int angle = 0; angle < 720; angle++) {
            rig.rotate(1);
            var p = rig.pose();
            assertEquals(x, rig.focusX());
            assertEquals(z, rig.focusZ());
            assertTrue(p.x() >= -48 && p.x() <= 53 && p.z() >= -26 && p.z() <= 60);
            assertTrue(p.pitch() >= 45 && p.pitch() <= 90);
            double yaw = Math.toRadians(p.yaw()), pitch = Math.toRadians(p.pitch());
            double distance = (p.y() - 64) / Math.sin(pitch);
            assertEquals(x, p.x() - Math.sin(yaw) * Math.cos(pitch) * distance, 1e-4);
            assertEquals(z, p.z() + Math.cos(yaw) * Math.cos(pitch) * distance, 1e-4);
        }
    }

    @Test
    void invalidControlValuesCannotCorruptTheCameraAndNewBoundsClampFocus() {
        var rig = rig();
        var before = rig.pose();
        rig.zoom(Double.NaN);
        rig.pan(Double.POSITIVE_INFINITY, 2);
        rig.rotate(Double.NaN);
        assertEquals(before, rig.pose());
        rig.bounds(new SurveyCameraRig.Bounds(20, 25, 25, 30, 70), false);
        assertTrue(rig.focusX() >= 16 && rig.focusZ() >= 21);
        rig.home();
        assertEquals(22.5, rig.focusX());
        assertEquals(27.5, rig.focusZ());
    }

    @Test
    void hugeReachKeepsFullPanBoundsWhileAltitudeRespectsLiveTerrainVisibility() {
        var rig = new SurveyCameraRig(new SurveyCameraRig.Bounds(-300, 300, -300, 300, 64));
        rig.framing(new SurveyCameraRig.Viewport(320, 240, 8, 40, 162, 198), 70, true);
        double requiredHeight = rig.height();
        assertTrue(requiredHeight > 144, "Huge reach needs a wider overview than a small river");
        rig.visibilityDistance(12 * 16);
        rig.home();
        assertEquals(144, rig.height());
        assertTrue(rig.overviewLimited());
        rig.zoom(-100);
        assertEquals(144, rig.height());
        rig.focus(300, -300);
        assertEquals(300, rig.focusX());
        assertEquals(-300, rig.focusZ());
        rig.zoom(100);
        assertEquals(SurveyCameraRig.MIN_HEIGHT, rig.height());
        rig.visibilityDistance(10000);
        rig.home();
        assertEquals(requiredHeight, rig.height(), 1e-8);
        assertFalse(rig.overviewLimited());
    }

    @Test
    void theLiveWorldIsCenteredInTheUnobscuredViewportAndHomeFitsItsExtent() {
        for (var view : new SurveyCameraRig.Viewport[] {
            new SurveyCameraRig.Viewport(320, 240, 8, 40, 162, 198),
            new SurveyCameraRig.Viewport(960, 540, 8, 40, 698, 498)
        }) {
            var rig = new SurveyCameraRig(new SurveyCameraRig.Bounds(-50, 50, -20, 20, 64));
            rig.framing(view, 70, true);
            // A target on the optical axis has NDC -m20,-m21 after the off-axis
            // perspective shift. Convert those to screen pixels explicitly.
            double centreX = (1 - view.projectionX()) * view.frameWidth() * .5;
            double centreY = (1 + view.projectionY()) * view.frameHeight() * .5;
            assertEquals((view.left() + view.right()) * .5, centreX, 1e-8);
            assertEquals((view.top() + view.bottom()) * .5, centreY, 1e-8);
            double scaleY = 1 / Math.tan(Math.toRadians(35));
            double scaleX = scaleY / (view.frameWidth() / view.frameHeight());
            for (int x : new int[] {-50, 50})
                for (int z : new int[] {-20, 20}) {
                    double screenX = centreX - x * scaleX / rig.height() * view.frameWidth() * .5;
                    double screenY = centreY - z * scaleY / rig.height() * view.frameHeight() * .5;
                    assertTrue(
                            screenX >= view.left() && screenX <= view.right(),
                            "Reach width must fit beside the sidebar");
                    assertTrue(
                            screenY >= view.top() && screenY <= view.bottom(),
                            "Reach length must fit between the header and footer");
                }
        }
    }
}
