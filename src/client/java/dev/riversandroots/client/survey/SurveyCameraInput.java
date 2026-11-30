package dev.riversandroots.client.survey;

import dev.riversandroots.restoration.SurveyCameraControls;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Shared key binding, mouse gestures and on-screen camera buttons; feature screens only select content. */
public final class SurveyCameraInput {
    public static final String HELP_PAN = "WASD / arrows: pan · Shift: faster · Q/E: rotate";
    public static final String HELP_ZOOM = "Wheel / +−: zoom · Left/middle-drag: pan";
    public static final String HELP_ORBIT = "Right-drag: orbit/tilt · T: tilt · H: home";
    private final Supplier<SurveyCameraView> view;
    private final Runnable changed;
    private final SurveyCameraControls controls = new SurveyCameraControls();
    private ButtonWidget tilt;

    public SurveyCameraInput(Supplier<SurveyCameraView> view, Runnable changed) {
        this.view = view;
        this.changed = changed;
    }

    public void addButtons(Consumer<ButtonWidget> add, int sideX) {
        tilt = button("Tilt view", 12, 45, 68, () -> press(SurveyCameraControls.Key.T));
        tilt.setTooltip(Tooltip.of(
                Text.literal("T: switch between bird's-eye and tilted view. Right-drag vertically to adjust tilt.")));
        add.accept(tilt);
        var home = button("Home", 84, 45, 44, () -> press(SurveyCameraControls.Key.H));
        home.setTooltip(Tooltip.of(Text.literal("H or Home: return to the overview.")));
        add.accept(home);
        boolean compact = sideX < 205;
        add.accept(button("−", compact ? 12 : 132, compact ? 69 : 45, 22, () -> zoom(-1)));
        add.accept(button("+", compact ? 38 : 158, compact ? 69 : 45, 22, () -> zoom(1)));
        refreshButtons();
    }

    private static ButtonWidget button(String label, int x, int y, int width, Runnable action) {
        return ButtonWidget.builder(Text.literal(label), unused -> action.run())
                .dimensions(x, y, width, 20)
                .build();
    }

    public static int noticeY(int sideX) {
        return sideX < 205 ? 95 : 73;
    }

    public void refreshButtons() {
        var current = view.get();
        if (tilt != null && current != null)
            tilt.setMessage(Text.literal(current.rig().pitch() > 80 ? "Tilt view" : "Bird's-eye"));
    }

    public void tick(boolean focused) {
        controls.tick(view.get(), focused);
    }

    public void clear() {
        controls.clear();
    }

    private boolean press(SurveyCameraControls.Key key) {
        if (!controls.keyPressed(key, view.get())) return false;
        refreshButtons();
        changed.run();
        return true;
    }

    public boolean keyPressed(int key) {
        return press(mapped(key));
    }

    public boolean keyReleased(int key) {
        return controls.keyReleased(mapped(key));
    }

    public boolean beginDrag(int button, double x, double y) {
        return controls.beginDrag(button, x, y);
    }

    public boolean drag(int button, double x, double y, double frameHeight) {
        if (!controls.drag(view.get(), button, x, y, frameHeight)) return false;
        refreshButtons();
        changed.run();
        return true;
    }

    public SurveyCameraControls.Release release(int button, double x, double y) {
        return controls.release(button, x, y);
    }

    public boolean zoom(double amount) {
        return controls.scroll(view.get(), amount);
    }

    private static SurveyCameraControls.Key mapped(int key) {
        return switch (key) {
            case GLFW.GLFW_KEY_W -> SurveyCameraControls.Key.W;
            case GLFW.GLFW_KEY_A -> SurveyCameraControls.Key.A;
            case GLFW.GLFW_KEY_S -> SurveyCameraControls.Key.S;
            case GLFW.GLFW_KEY_D -> SurveyCameraControls.Key.D;
            case GLFW.GLFW_KEY_UP -> SurveyCameraControls.Key.UP;
            case GLFW.GLFW_KEY_DOWN -> SurveyCameraControls.Key.DOWN;
            case GLFW.GLFW_KEY_LEFT -> SurveyCameraControls.Key.LEFT;
            case GLFW.GLFW_KEY_RIGHT -> SurveyCameraControls.Key.RIGHT;
            case GLFW.GLFW_KEY_Q -> SurveyCameraControls.Key.Q;
            case GLFW.GLFW_KEY_E -> SurveyCameraControls.Key.E;
            case GLFW.GLFW_KEY_LEFT_SHIFT -> SurveyCameraControls.Key.LEFT_SHIFT;
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> SurveyCameraControls.Key.RIGHT_SHIFT;
            case GLFW.GLFW_KEY_H -> SurveyCameraControls.Key.H;
            case GLFW.GLFW_KEY_HOME -> SurveyCameraControls.Key.HOME;
            case GLFW.GLFW_KEY_T -> SurveyCameraControls.Key.T;
            case GLFW.GLFW_KEY_EQUAL -> SurveyCameraControls.Key.EQUAL;
            case GLFW.GLFW_KEY_KP_ADD -> SurveyCameraControls.Key.KP_ADD;
            case GLFW.GLFW_KEY_MINUS -> SurveyCameraControls.Key.MINUS;
            case GLFW.GLFW_KEY_KP_SUBTRACT -> SurveyCameraControls.Key.KP_SUBTRACT;
            default -> null;
        };
    }
}
