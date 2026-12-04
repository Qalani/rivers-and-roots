package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.CarrierHutBlockEntity;
import dev.riversandroots.fishery.CarrierHutScreenHandler;
import dev.riversandroots.network.LandingNamePayload;
import dev.riversandroots.network.RenameLandingPayload;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The Porter Hut menu: name, status, where its Coglings carry to (a searchable list of nearby huts), the Send
 * and Bring back samples, and the crew controls. Everything here is the hut's own state, shared with the hub.
 */
public final class CarrierHutScreen extends HandledScreen<CarrierHutScreenHandler> {
    private static final int GOOD = 0xFF9AC6AA, ATTENTION = 0xFFE7D195, PROBLEM = 0xFFE7A08C, QUIET = 0xFFB8C4B0;
    private static final int INK = 0xFFE9EEDC, MUTED = 0xFFAFCCBD, DIM = 0xFF89A595, LABEL = 0xFFD7E0C8;
    private ButtonWidget route, carryTo, unlink, bringBack, pause, recall, dismiss, saveName;
    private TextFieldWidget nameField;
    private String savedName;
    private boolean pendingName;

    @Nullable
    private StopDropdown dropdown;
    /** Per route, the offered destination shown as linked: from the opening data, then from the player's picks. */
    private final int[] chosen = new int[CarrierHutBlockEntity.MAX_ROUTES];

    private int picked = -1, pickedRoute = -1;

    private String feedback = "";
    private boolean feedbackGood = true;
    private int feedbackTicks;

    public CarrierHutScreen(CarrierHutScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        backgroundWidth = CarrierHutScreenHandler.WIDTH;
        backgroundHeight = CarrierHutScreenHandler.HEIGHT;
        playerInventoryTitleX = CarrierHutScreenHandler.INVENTORY_X;
        playerInventoryTitleY = CarrierHutScreenHandler.INVENTORY_Y - 11;
        savedName = handler.opening().name();
        var options = handler.opening().options();
        java.util.Arrays.fill(chosen, -1);
        for (int i = 0; i < options.size(); i++) {
            int linked = options.get(i).route();
            if (linked >= 0 && linked < chosen.length) chosen[linked] = i;
        }
    }

    @Override
    protected void init() {
        super.init();
        String editing = nameField == null ? savedName : nameField.getText();
        nameField = new TextFieldWidget(textRenderer, x + 9, y + 5, 152, 14, Text.literal("Hut name"));
        nameField.setMaxLength(RenameLandingPayload.MAX_NAME_LENGTH);
        nameField.setText(editing);
        nameField.setPlaceholder(Text.literal("Save empty for a generated name"));
        nameField.setTooltip(
                Tooltip.of(
                        Text.literal(
                                "Hut name, up to 48 characters. The hub and other huts list it. Clear it and save to get a generated one.")));
        nameField.setChangedListener(value -> updateButtons());
        addDrawableChild(nameField);
        saveName = addDrawableChild(ButtonWidget.builder(Text.literal("Save"), b -> saveName())
                .dimensions(x + 165, y + 4, 40, 16)
                .build());
        route = action(CarrierHutScreenHandler.NEXT_ROUTE, "", 8, 62, 54);
        carryTo = addDrawableChild(ButtonWidget.builder(Text.literal(""), b -> toggleDropdown())
                .dimensions(x + 66, y + 62, 128, 16)
                .build());
        unlink = action(CarrierHutScreenHandler.UNLINK, "Unlink", 198, 62, 50);
        unlink.setTooltip(
                Tooltip.of(Text.literal("Forget this route's destination. Its Coglings that are out walk home.")));
        bringBack = action(CarrierHutScreenHandler.BRING_BACK, "", 8, 114, 84);
        pause = action(CarrierHutScreenHandler.PAUSE, "Pause", 96, 114, 48);
        recall = action(CarrierHutScreenHandler.RECALL, "Recall", 148, 114, 48);
        recall.setTooltip(Tooltip.of(Text.literal("Turn every Cogling out on this route for home, cargo and all.")));
        dismiss = action(CarrierHutScreenHandler.DISMISS, "Dismiss", 200, 114, 48);
        dismiss.setTooltip(Tooltip.of(Text.literal(
                "Send one idle Cogling on the doorstep away; it leaves a Cogling item behind to hire elsewhere.")));
        updateButtons();
    }

    private ButtonWidget action(int id, String label, int left, int top, int width) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> click(id))
                .dimensions(x + left, y + top, width, 16)
                .build());
    }

    private void click(int id) {
        if (client != null && client.interactionManager != null)
            client.interactionManager.clickButton(handler.syncId, id);
    }

    private void saveName() {
        if (pendingName || nameField.getText().equals(savedName)) return;
        pendingName = true;
        ClientPlayNetworking.send(new RenameLandingPayload(handler.syncId, nameField.getText()));
        updateButtons();
    }

    @Override
    protected void handledScreenTick() {
        super.handledScreenTick();
        if (feedbackTicks > 0) feedbackTicks--;
        updateButtons();
    }

    @Nullable
    private CarrierHutScreenHandler.Option linkedOption() {
        var options = handler.opening().options();
        int linked = chosen[Math.clamp(handler.route(), 0, chosen.length - 1)];
        return handler.linked() && linked >= 0 && linked < options.size() ? options.get(linked) : null;
    }

    private void updateButtons() {
        if (pause == null) return;
        var linked = linkedOption();
        String target = !handler.linked() ? "not linked" : linked == null ? "a hut out of view" : linked.name();
        carryTo.setMessage(Text.literal(textRenderer.trimToWidth("To: " + target, 112) + " ▾"));
        route.setMessage(Text.literal("Route " + (handler.route() + 1) + " ▸"));
        route.setTooltip(Tooltip.of(Text.literal("This hut runs up to " + CarrierHutBlockEntity.MAX_ROUTES
                + " routes, each to a different hut with its own samples. Every route needs a Cogling of its own. "
                + handler.linkedRoutes() + " linked, " + handler.porters() + " Cogling"
                + (handler.porters() == 1 ? "" : "s") + " hired. Click to show the next route.")));
        carryTo.active = !handler.opening().options().isEmpty() || dropdown != null;
        carryTo.setTooltip(
                Tooltip.of(
                        Text.literal(
                                handler.opening().options().isEmpty()
                                        ? "No other Porter Hut within " + CarrierHutBlockEntity.RANGE
                                                + " blocks. Build one against a chest, fishery, landing, depot or their storage."
                                        : "Pick a hut within " + CarrierHutBlockEntity.RANGE
                                                + " blocks. The footpath is checked when you pick it; the Transport Hub shows the same link.")));
        unlink.active = handler.linked() || handler.away() > 0;
        bringBack.setMessage(Text.literal("Bring back: " + (handler.returnCargoEnabled() ? "On" : "Off")));
        bringBack.setTooltip(Tooltip.of(Text.literal(
                "On: after unloading, Coglings bring the other hut's goods matching Bring back home. Anything Send"
                        + " would carry straight out again is left there, so goods never bounce.")));
        pause.setMessage(Text.literal(handler.paused() ? "Resume" : "Pause"));
        pause.setTooltip(Tooltip.of(Text.literal(
                handler.paused()
                        ? "Let Coglings set out again."
                        : "Keep Coglings at home. Those already out finish their trip.")));
        recall.active = handler.away() > 0;
        dismiss.active = handler.porters() > 0;
        saveName.active = !pendingName && !nameField.getText().equals(savedName);
        saveName.setMessage(Text.literal(pendingName ? "..." : "Save"));
    }

    private void toggleDropdown() {
        if (dropdown != null) {
            dropdown = null;
            return;
        }
        var options = handler.opening().options();
        var current = linkedOption();
        dropdown = new StopDropdown(
                textRenderer,
                carryTo.getX(),
                carryTo.getY() + carryTo.getHeight() + 1,
                carryTo.getWidth() + 54,
                height - 6,
                "Search huts…",
                "No other Porter Hut within " + CarrierHutBlockEntity.RANGE + " blocks.",
                current == null ? null : current.pos(),
                this::entries,
                pos -> {
                    dropdown = null;
                    for (int i = 0; i < options.size(); i++)
                        if (options.get(i).pos().equals(pos)) {
                            picked = i;
                            pickedRoute = handler.route();
                            click(CarrierHutScreenHandler.LINK + i);
                        }
                });
    }

    private List<StopDropdown.Entry> entries() {
        List<StopDropdown.Entry> entries = new ArrayList<>();
        var options = handler.opening().options();
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            int shown = Math.clamp(handler.route(), 0, chosen.length - 1);
            boolean linked = handler.linked() && i == chosen[shown];
            int other = -1;
            for (int r = 0; r < chosen.length; r++) if (r != shown && chosen[r] == i) other = r;
            entries.add(new StopDropdown.Entry(
                    option.pos(),
                    option.name(),
                    option.distance() + " blocks · serves " + option.serves(),
                    linked ? GOOD : DIM,
                    MUTED,
                    linked ? "linked" : other >= 0 ? "route " + (other + 1) : "",
                    ATTENTION,
                    "hut porter carrier cogling footpath " + option.serves()));
        }
        return entries;
    }

    /** Rename confirmations and action results for the open hut menu. */
    public static void accept(LandingNamePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof CarrierHutScreen screen) || screen.handler.syncId != payload.syncId())
            return;
        boolean replaceInput = screen.pendingName || screen.nameField.getText().equals(screen.savedName);
        screen.savedName = payload.name();
        if (screen.pendingName && payload.accepted() && replaceInput) screen.nameField.setText(payload.name());
        screen.pendingName = false;
        if (screen.picked >= 0) {
            if (payload.accepted() && screen.pickedRoute >= 0 && screen.pickedRoute < screen.chosen.length)
                screen.chosen[screen.pickedRoute] = screen.picked;
            screen.picked = -1;
            screen.pickedRoute = -1;
        }
        screen.feedback = payload.message();
        screen.feedbackGood = payload.accepted();
        screen.feedbackTicks = 120;
        screen.updateButtons();
    }

    private static int toneColor(CarrierHutBlockEntity.Tone tone) {
        return switch (tone) {
            case GOOD -> GOOD;
            case ATTENTION -> ATTENTION;
            case PROBLEM -> PROBLEM;
            case QUIET -> QUIET;
        };
    }

    @Override
    protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        panel(context, x, y, backgroundWidth, backgroundHeight, 0xFF84734F, 0xFF304B3E);
        panel(context, x + 6, y + 23, backgroundWidth - 12, 36, 0xFF66836B, 0xFF233D33);
        panel(context, x + 6, y + 80, backgroundWidth - 12, 31, 0xFF66836B, 0xFF233D33);
        for (int i = 0; i < 6; i++) {
            slot(context, CarrierHutScreenHandler.SEND_X + i * 18, CarrierHutScreenHandler.SAMPLE_Y, true);
            slot(context, CarrierHutScreenHandler.BACK_X + i * 18, CarrierHutScreenHandler.SAMPLE_Y, true);
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                slot(
                        context,
                        CarrierHutScreenHandler.INVENTORY_X + col * 18,
                        CarrierHutScreenHandler.INVENTORY_Y + row * 18,
                        false);
        for (int col = 0; col < 9; col++)
            slot(
                    context,
                    CarrierHutScreenHandler.INVENTORY_X + col * 18,
                    CarrierHutScreenHandler.INVENTORY_Y + 58,
                    false);
        // Crew pips: filled for each hired Cogling, ringed when out on the footpath.
        for (int i = 0; i < CarrierHutBlockEntity.MAX_PORTERS; i++) {
            int left = x + 216 + i * 11, top = y + 7;
            boolean hired = i < handler.porters();
            context.fill(left, top, left + 8, top + 8, hired ? 0xFFC2B17C : 0xFF1D3028);
            context.fill(
                    left + 1,
                    top + 1,
                    left + 7,
                    top + 7,
                    hired ? (i < handler.awayFromHut() ? GOOD : 0xFF7E9B83) : 0xFF233D33);
        }
    }

    private static void panel(DrawContext context, int left, int top, int width, int height, int edge, int inside) {
        context.fill(left, top, left + width, top + height, edge);
        context.fill(left + 1, top + 1, left + width - 1, top + height - 1, inside);
    }

    private void slot(DrawContext context, int left, int top, boolean ghost) {
        panel(
                context,
                x + left - 1,
                y + top - 1,
                18,
                18,
                ghost ? 0xFFC2B17C : 0xFF1B2B23,
                ghost ? 0xFF3F5947 : 0xFF718271);
        context.fill(x + left, y + top, x + left + 16, y + top + 1, 0xFF9AA78B);
    }

    @Override
    protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        var status = handler.status();
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth("Route " + (handler.route() + 1) + " · " + status.label(), 236),
                10,
                27,
                toneColor(status.tone()),
                false);
        context.drawText(textRenderer, textRenderer.trimToWidth(status.hint(), 236), 10, 38, MUTED, false);
        String line = feedbackTicks > 0
                ? feedback
                : "Serves "
                        + (handler.opening().serves().isEmpty()
                                ? "nothing yet"
                                : handler.opening().serves())
                        + " · Coglings " + handler.porters() + " of " + CarrierHutBlockEntity.MAX_PORTERS
                        + (handler.away() > 0 ? " · " + handler.away() + " out" : "")
                        + (handler.linked() ? " · " + handler.pathLength() + " steps" : "");
        int color = feedbackTicks > 0 ? (feedbackGood ? GOOD : PROBLEM) : LABEL;
        context.drawText(textRenderer, textRenderer.trimToWidth(line, 236), 10, 49, color, false);
        context.drawText(textRenderer, "Send · out to B", CarrierHutScreenHandler.SEND_X, 82, LABEL, false);
        context.drawText(textRenderer, "Bring back · home", CarrierHutScreenHandler.BACK_X, 82, LABEL, false);
        if (!handler.hasSamples(false))
            context.drawText(textRenderer, "any", CarrierHutScreenHandler.SEND_X + 93, 82, DIM, false);
        if (!handler.hasSamples(true))
            context.drawText(textRenderer, "any", CarrierHutScreenHandler.BACK_X + 93, 82, DIM, false);
        context.drawText(
                textRenderer, playerInventoryTitle, playerInventoryTitleX, playerInventoryTitleY, LABEL, false);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        if (dropdown != null) {
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 300);
            dropdown.render(context, mouseX, mouseY, delta);
            String tip = dropdown.tooltip(mouseX, mouseY);
            if (tip != null)
                context.drawTooltip(
                        textRenderer,
                        java.util.Arrays.stream(tip.split("\n"))
                                .map(Text::literal)
                                .map(t -> (Text) t)
                                .toList(),
                        mouseX,
                        mouseY);
            context.getMatrices().pop();
            return;
        }
        drawMouseoverTooltip(context, mouseX, mouseY);
        boolean overSamples = mouseY >= y + CarrierHutScreenHandler.SAMPLE_Y
                && mouseY < y + CarrierHutScreenHandler.SAMPLE_Y + 16
                && mouseX >= x + CarrierHutScreenHandler.SEND_X
                && mouseX < x + CarrierHutScreenHandler.BACK_X + 108;
        if (overSamples && (focusedSlot == null || !focusedSlot.hasStack()))
            context.drawOrderedTooltip(
                    textRenderer,
                    textRenderer.wrapLines(
                            Text.literal("Click with an item to add it as a sample; it stays in your hand. Right-click"
                                    + " or shift-click a sample to remove it. Empty means any cargo. The Transport"
                                    + " Hub's Cargo tab edits these same samples."),
                            220),
                    mouseX,
                    mouseY);
        if (mouseX >= x + 6 && mouseX < x + backgroundWidth - 6 && mouseY >= y + 23 && mouseY < y + 59) {
            var status = handler.status();
            context.drawOrderedTooltip(
                    textRenderer,
                    textRenderer.wrapLines(Text.literal(status.label() + "\n" + status.hint()), 230),
                    mouseX,
                    mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (dropdown != null) {
            if (dropdown.mouseClicked(mouseX, mouseY, button)) return true;
            dropdown = null;
            if (carryTo.isMouseOver(mouseX, mouseY)) return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (dropdown != null && dropdown.contains(mouseX, mouseY)) {
            dropdown.scroll(vertical);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (dropdown != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                dropdown = null;
                return true;
            }
            return dropdown.keyPressed(keyCode, scanCode, modifiers);
        }
        if (nameField != null
                && nameField.isFocused()
                && keyCode != GLFW.GLFW_KEY_ESCAPE
                && keyCode != GLFW.GLFW_KEY_TAB) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                saveName();
                return true;
            }
            nameField.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (dropdown != null) return dropdown.charTyped(chr, modifiers);
        return super.charTyped(chr, modifiers);
    }
}
