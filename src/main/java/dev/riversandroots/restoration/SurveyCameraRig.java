package dev.riversandroots.restoration;

/** Pure camera controls. The eye orbits a bounded surveyed target; it never moves the player. */
public final class SurveyCameraRig {
    public static final double MIN_HEIGHT = 12, MAX_HEIGHT = 1024;

    public record Bounds(double minX, double maxX, double minZ, double maxZ, double surfaceY) {
        public Bounds {
            if (!Double.isFinite(minX + maxX + minZ + maxZ + surfaceY) || minX > maxX || minZ > maxZ)
                throw new IllegalArgumentException("Invalid survey camera bounds");
        }
    }

    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    public record Viewport(
            double frameWidth, double frameHeight, double left, double top, double right, double bottom) {
        public Viewport {
            if (!Double.isFinite(frameWidth + frameHeight + left + top + right + bottom)
                    || frameWidth <= 0
                    || frameHeight <= 0
                    || left < 0
                    || top < 0
                    || right > frameWidth
                    || bottom > frameHeight
                    || right <= left
                    || bottom <= top) throw new IllegalArgumentException("Invalid survey viewport");
        }
        /** OpenGL perspective m20/m21 offsets, centered on this on-screen rectangle. */
        public double projectionX() {
            return 1 - (left + right) / frameWidth;
        }

        public double projectionY() {
            return (top + bottom) / frameHeight - 1;
        }

        public double widthFraction() {
            return (right - left) / frameWidth;
        }

        public double heightFraction() {
            return (bottom - top) / frameHeight;
        }
    }

    private Bounds bounds;
    private double x, z, height, yaw, pitch = 90;
    private double fov = 70, aspect = 16.0 / 9, widthFraction = 1, heightFraction = 1;
    private double heightLimit = MAX_HEIGHT;

    public SurveyCameraRig(Bounds bounds) {
        this.bounds = bounds;
        home();
    }

    public Bounds bounds() {
        return bounds;
    }

    public double focusX() {
        return x;
    }

    public double focusZ() {
        return z;
    }

    public double height() {
        return height;
    }

    public double yaw() {
        return yaw;
    }

    public double pitch() {
        return pitch;
    }

    public double heightLimit() {
        return heightLimit;
    }

    public boolean overviewLimited() {
        return fittedHeight() > heightLimit;
    }

    public void bounds(Bounds next, boolean recenter) {
        bounds = next;
        if (recenter) home();
        else focus(x, z);
    }

    public void home() {
        x = (bounds.minX + bounds.maxX) * .5;
        z = (bounds.minZ + bounds.maxZ) * .5;
        height = clamp(fittedHeight(), Math.min(22, heightLimit), heightLimit);
        yaw = 0;
        pitch = 90;
    }
    /** Fog and chunk visibility still belong to Minecraft. Keep the ground visible. */
    public void visibilityDistance(double blocks) {
        if (!Double.isFinite(blocks) || blocks <= 0) return;
        heightLimit = clamp(blocks * .75, MIN_HEIGHT, MAX_HEIGHT);
        height = clamp(height, MIN_HEIGHT, heightLimit);
    }

    private double fittedHeight() {
        double tangent = Math.tan(Math.toRadians(fov * .5));
        double horizontalFit = (bounds.maxX - bounds.minX + 6) / (2 * tangent * aspect * widthFraction);
        double verticalFit = (bounds.maxZ - bounds.minZ + 6) / (2 * tangent * heightFraction);
        return Math.max(horizontalFit, verticalFit) * 1.08;
    }

    public void framing(Viewport viewport, double verticalFov, boolean recenter) {
        if (!Double.isFinite(verticalFov)) return;
        fov = clamp(verticalFov, 30, 110);
        aspect = viewport.frameWidth / viewport.frameHeight;
        widthFraction = viewport.widthFraction();
        heightFraction = viewport.heightFraction();
        if (recenter) home();
    }

    public void focus(double nextX, double nextZ) {
        if (!Double.isFinite(nextX + nextZ)) return;
        x = clamp(nextX, bounds.minX - 4, bounds.maxX + 4);
        z = clamp(nextZ, bounds.minZ - 4, bounds.maxZ + 4);
    }
    /** Positive forward moves toward the top of the camera's image. */
    public void pan(double forward, double right) {
        pan(forward, right, pose().yaw());
    }
    /** Use the displayed yaw while the camera is easing towards a new rotation. */
    public void pan(double forward, double right, double viewYaw) {
        if (!Double.isFinite(forward + right + viewYaw)) return;
        double radians = Math.toRadians(viewYaw);
        // Minecraft's Camera rotates by PI - yaw. Its positive image X axis
        // points towards negative world X at yaw zero, unlike a compass map.
        focus(
                x - Math.sin(radians) * forward - Math.cos(radians) * right,
                z + Math.cos(radians) * forward - Math.sin(radians) * right);
    }
    /** Dragging grabs the terrain: moving the mouse right moves the scene right. */
    public void grab(double deltaX, double deltaY, double frameHeight, double viewYaw, double viewPitch) {
        if (!Double.isFinite(deltaX + deltaY + frameHeight + viewYaw + viewPitch) || frameHeight <= 0) return;
        double groundPitch = Math.toRadians(clamp(viewPitch, 30, 90));
        double unitsPerPixel = 2 * height * Math.tan(Math.toRadians(fov * .5)) / frameHeight / Math.sin(groundPitch);
        pan(deltaY * unitsPerPixel / Math.sin(groundPitch), -deltaX * unitsPerPixel, viewYaw);
    }

    public void rotate(double degrees) {
        if (Double.isFinite(degrees)) yaw = wrap(yaw + degrees);
    }

    public void zoom(double amount) {
        if (Double.isFinite(amount))
            height = clamp(height * Math.exp(-clamp(amount, -20, 20) * .14), MIN_HEIGHT, heightLimit);
    }

    public void toggleTilt() {
        pitch = pitch > 80 ? 58 : 90;
    }

    public void tilt(double amount) {
        if (Double.isFinite(amount)) pitch = clamp(pitch + amount, 45, 90);
    }

    public Pose pose() {
        double radians = Math.toRadians(yaw);
        double horizontal = height / Math.tan(Math.toRadians(pitch));
        // A tilted view may orbit a little outside the banks, but cannot become
        // an unrestricted camera elsewhere in the world.
        double eyeX = clamp(x + Math.sin(radians) * horizontal, bounds.minX - 18, bounds.maxX + 18);
        double eyeZ = clamp(z - Math.cos(radians) * horizontal, bounds.minZ - 18, bounds.maxZ + 18);
        double offsetX = x - eyeX, offsetZ = z - eyeZ;
        double horizontalDistance = Math.hypot(offsetX, offsetZ);
        float actualYaw =
                horizontalDistance < 1e-8 ? (float) yaw : (float) Math.toDegrees(Math.atan2(-offsetX, offsetZ));
        float actualPitch = (float) Math.toDegrees(Math.atan2(height, horizontalDistance));
        return new Pose(eyeX, bounds.surfaceY + height, eyeZ, actualYaw, actualPitch);
    }

    public static double wrap(double degrees) {
        return ((degrees + 180) % 360 + 360) % 360 - 180;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
