package dev.riversandroots.riverkeeper;

/** Client-time cloth hinges; no world scans, timers or entity tick changes are needed. */
public final class RiverkeeperPennantAnimation {
    public static final float MAST_X = .135F, MAST_Y = .13F, MAST_Z = .205F;
    public static final float CLOTH_Y = 6.1F / 16, CLOTH_Z = .24F / 16;
    public static final float PANEL_LENGTH = 1.55F / 16;

    public record Pose(float root, float middle, float tip) {}

    private RiverkeeperPennantAnimation() {}

    public static Pose pose(float age, long identity, boolean cruising) {
        double time = Float.isFinite(age) ? age : 0;
        double phase = ((identity ^ (identity >>> 32)) & 0xFFFF) * (Math.PI * 2 / 65536);
        double strength = cruising ? 1 : .68;
        // The clock stays the same when mooring changes, so departure cannot reset the flutter.
        return new Pose(
                (float) (4 + Math.sin(time * .09 + phase) * 3 * strength),
                (float) (Math.sin(time * .09 + phase - .65) * 6 * strength),
                (float) (Math.sin(time * .09 + phase - 1.30) * 10 * strength));
    }
}
