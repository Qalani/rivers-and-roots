package dev.riversandroots.restoration;

import java.util.EnumSet;

/** One input state machine for every survey-camera screen, independent of Minecraft's UI. */
public final class SurveyCameraControls {
    public enum Key {
        W,
        A,
        S,
        D,
        UP,
        DOWN,
        LEFT,
        RIGHT,
        Q,
        E,
        LEFT_SHIFT,
        RIGHT_SHIFT,
        H,
        HOME,
        T,
        EQUAL,
        KP_ADD,
        MINUS,
        KP_SUBTRACT
    }

    public interface View {
        SurveyCameraRig rig();

        void pan(double forward, double right);

        void grab(double deltaX, double deltaY, double frameHeight);

        void home();
    }

    public record Release(boolean handled, boolean click) {}

    private final EnumSet<Key> held = EnumSet.noneOf(Key.class);
    private int dragButton = -1;
    private double pressX, pressY, dragDistance;

    public boolean keyPressed(Key key, View view) {
        if (key == null || view == null) return false;
        switch (key) {
            case W, A, S, D, UP, DOWN, LEFT, RIGHT, Q, E, LEFT_SHIFT, RIGHT_SHIFT -> {
                held.add(key);
            }
            case H, HOME -> view.home();
            case T -> view.rig().toggleTilt();
            case EQUAL, KP_ADD -> view.rig().zoom(1);
            case MINUS, KP_SUBTRACT -> view.rig().zoom(-1);
        }
        return true;
    }

    public boolean keyReleased(Key key) {
        return key != null && held.remove(key);
    }

    public void tick(View view, boolean windowFocused) {
        if (!windowFocused || view == null) {
            clear();
            return;
        }
        double forward = axis(Key.W, Key.UP) - axis(Key.S, Key.DOWN);
        double right = axis(Key.D, Key.RIGHT) - axis(Key.A, Key.LEFT);
        double speed = view.rig().height()
                * .016
                * (held.contains(Key.LEFT_SHIFT) || held.contains(Key.RIGHT_SHIFT) ? 1.8 : 1);
        double length = Math.hypot(forward, right);
        if (length > 0) view.pan(forward / length * speed, right / length * speed);
        if (held.contains(Key.Q)) view.rig().rotate(-2.5);
        if (held.contains(Key.E)) view.rig().rotate(2.5);
    }

    private int axis(Key a, Key b) {
        return held.contains(a) || held.contains(b) ? 1 : 0;
    }

    public boolean beginDrag(int button, double x, double y) {
        if (button < 0 || button > 2 || !Double.isFinite(x + y)) return false;
        dragButton = button;
        pressX = x;
        pressY = y;
        dragDistance = 0;
        return true;
    }

    public boolean drag(View view, int button, double deltaX, double deltaY, double frameHeight) {
        if (button != dragButton || view == null) return false;
        if (!Double.isFinite(deltaX + deltaY)) return true;
        dragDistance += Math.abs(deltaX) + Math.abs(deltaY);
        if (button == 1) {
            view.rig().rotate(deltaX * .4);
            view.rig().tilt(deltaY * .3);
        } else view.grab(deltaX, deltaY, frameHeight);
        return true;
    }

    public Release release(int button, double x, double y) {
        if (button != dragButton) return new Release(false, false);
        dragButton = -1;
        return new Release(true, button == 0 && dragDistance < 4 && Math.hypot(x - pressX, y - pressY) < 4);
    }

    public boolean scroll(View view, double amount) {
        if (view == null) return false;
        view.rig().zoom(amount);
        return true;
    }

    public void clear() {
        held.clear();
        dragButton = -1;
        dragDistance = 0;
    }
}
