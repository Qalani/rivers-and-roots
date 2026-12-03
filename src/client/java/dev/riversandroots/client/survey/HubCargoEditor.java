package dev.riversandroots.client.survey;

import dev.riversandroots.network.TransportHubPayload;
import java.util.List;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;

/**
 * The hub's Cargo tab: A's Send and Bring back sample grids, edited in place. Clicking a slot opens a picker of
 * the player's own inventory beside the panel; the server copies the chosen stack, so nothing leaves the
 * inventory. The grids show the stop's single saved filter, the same one its own menu edits.
 */
final class HubCargoEditor {
    static final int SLOTS = 6, CELL = 18, SPACING = 20;
    /** Rows below the panel top: delivers-to line, Send label and slots, Bring back label and slots. */
    static final int SEND_ROW = 23, RETURN_ROW = 57, TOGGLE_ROW = 80, HINT_ROW = 104;

    private static final int PICKER_W = 8 + 9 * CELL, PICKER_H = 18 + 4 * CELL + 4 + 4;
    private static final int PANEL = 0xF2142F32, EDGE = 0xFFFFD77D, SLOT = 0xFF0F2425, SLOT_EDGE = 0xFF4F7B76;
    private static final int SELECTED = 0xFFFFDF8C, HOVER = 0xFF7FB7A8;
    private static final int INK = 0xFFF2EDD9, MUTED = 0xFFB2D3C9, DIM = 0xFF7F978F;

    interface Sender {
        void sample(int sampleSlot, int inventorySlot);
    }

    private final TextRenderer font;
    private final Sender sender;
    private int x, top, width, pickerX, pickerY;
    /** The sample slot being filled (0–5 Send, 6–11 Bring back), or -1 with the picker closed. */
    private int selected = -1;

    private int cooldown;

    HubCargoEditor(TextRenderer font, Sender sender) {
        this.font = font;
        this.sender = sender;
    }

    /** Places the grids at the panel's left edge and the picker just left of the panel. */
    void layout(int x, int top, int width, int panelLeft, int screenHeight) {
        this.x = x;
        this.top = top;
        this.width = width;
        pickerX = Math.max(8, panelLeft - PICKER_W - 6);
        int anchor = selected < 0 ? top : slotY(selected);
        pickerY = Math.clamp(anchor - 24, 44, Math.max(44, screenHeight - PICKER_H - 8));
    }

    int toggleY() {
        return top + TOGGLE_ROW;
    }

    void tick() {
        if (cooldown > 0) cooldown--;
    }

    boolean pickerOpen() {
        return selected >= 0;
    }

    void close() {
        selected = -1;
    }

    private int slotX(int slot) {
        return x + (slot % SLOTS) * SPACING;
    }

    private int slotY(int slot) {
        return top + (slot < SLOTS ? SEND_ROW : RETURN_ROW);
    }

    private static List<ItemStack> samples(TransportHubPayload.LandingView s, boolean returning) {
        return returning ? s.returnSamples() : s.sendSamples();
    }

    private int slotAt(double mouseX, double mouseY) {
        for (int slot = 0; slot < SLOTS * 2; slot++)
            if (mouseX >= slotX(slot)
                    && mouseX < slotX(slot) + CELL
                    && mouseY >= slotY(slot)
                    && mouseY < slotY(slot) + CELL) return slot;
        return -1;
    }

    /** The inventory index under the mouse in the picker: main rows 9–35 above the hotbar 0–8. */
    private int inventoryAt(double mouseX, double mouseY) {
        if (!pickerOpen()) return -1;
        for (int index = 0; index < 36; index++) {
            int cx = cellX(index), cy = cellY(index);
            if (mouseX >= cx && mouseX < cx + CELL && mouseY >= cy && mouseY < cy + CELL) return index;
        }
        return -1;
    }

    private int cellX(int index) {
        return pickerX + 4 + (index % 9) * CELL;
    }

    private int cellY(int index) {
        return index < 9 ? pickerY + 16 + 3 * CELL + 4 : pickerY + 16 + (index / 9 - 1) * CELL;
    }

    boolean contains(double mouseX, double mouseY) {
        return pickerOpen()
                && mouseX >= pickerX
                && mouseX < pickerX + PICKER_W
                && mouseY >= pickerY
                && mouseY < pickerY + PICKER_H;
    }

    void render(
            DrawContext context,
            TransportHubPayload.LandingView s,
            @Nullable TransportHubPayload.LandingView b,
            int mouseX,
            int mouseY) {
        context.drawText(
                font,
                trim(
                        s.hasDestination()
                                ? "Delivers to " + (b == null ? "a stop out of view" : b.name())
                                : "No route yet"),
                x,
                top,
                MUTED,
                false);
        label(context, "Send · A → B", s.sendSamples(), top + SEND_ROW - 11);
        label(context, "Bring back · B → A", s.returnSamples(), top + RETURN_ROW - 11);
        int hover = slotAt(mouseX, mouseY);
        for (int slot = 0; slot < SLOTS * 2; slot++) {
            var list = samples(s, slot >= SLOTS);
            int index = slot % SLOTS, sx = slotX(slot), sy = slotY(slot);
            boolean chosen = slot == selected;
            context.fill(sx, sy, sx + CELL, sy + CELL, chosen ? SELECTED : hover == slot ? HOVER : SLOT_EDGE);
            context.fill(sx + 1, sy + 1, sx + CELL - 1, sy + CELL - 1, SLOT);
            if (index < list.size()) context.drawItem(list.get(index), sx + 1, sy + 1);
            else if (index == list.size() && !chosen) context.drawText(font, "+", sx + 6, sy + 5, DIM, false);
        }
        int y = top + HINT_ROW;
        for (var line : font.wrapLines(
                Text.literal("Click a slot, then an item from your inventory; right-click a slot to clear it. "
                        + "Empty means any cargo. These are " + s.name() + "'s own settings, shared with its menu."),
                width)) {
            context.drawText(font, line, x, y, DIM, false);
            y += 10;
        }
    }

    /**
     * The picker and any hover text, drawn above the hub's buttons. Returns true when the mouse is over the
     * picker or a sample slot, so the screen shows no other tooltip there.
     */
    boolean renderOverlay(
            DrawContext context,
            TransportHubPayload.LandingView s,
            @Nullable PlayerInventory inventory,
            int mouseX,
            int mouseY) {
        renderPicker(context, inventory, mouseX, mouseY);
        if (contains(mouseX, mouseY)) return true;
        int hover = slotAt(mouseX, mouseY);
        if (hover < 0) return false;
        var list = samples(s, hover >= SLOTS);
        int index = hover % SLOTS;
        if (index < list.size()) context.drawItemTooltip(font, list.get(index), mouseX, mouseY);
        else
            context.drawTooltip(
                    font,
                    Text.literal(
                            hover >= SLOTS
                                    ? "Add something to bring back from B to A"
                                    : "Add something to send from A to B"),
                    mouseX,
                    mouseY);
        return true;
    }

    private void label(DrawContext context, String text, List<ItemStack> samples, int y) {
        context.drawText(font, trim(text + (samples.isEmpty() ? " · any cargo" : "")), x, y, INK, false);
    }

    private String trim(String text) {
        return font.getWidth(text) <= width ? text : font.trimToWidth(text, width - 6) + "…";
    }

    /** The inventory picker, drawn over the map beside the panel. */
    private void renderPicker(DrawContext context, @Nullable PlayerInventory inventory, int mouseX, int mouseY) {
        if (!pickerOpen() || inventory == null) return;
        context.fill(pickerX, pickerY, pickerX + PICKER_W, pickerY + PICKER_H, PANEL);
        context.drawBorder(pickerX, pickerY, PICKER_W, PICKER_H, 0xFF619496);
        context.fill(pickerX, pickerY, pickerX + PICKER_W, pickerY + 1, EDGE);
        context.drawText(
                font,
                (selected >= SLOTS ? "Bring back" : "Send") + " sample " + (selected % SLOTS + 1) + " · pick an item",
                pickerX + 4,
                pickerY + 4,
                INK,
                false);
        int hover = inventoryAt(mouseX, mouseY);
        for (int index = 0; index < 36; index++) {
            int cx = cellX(index), cy = cellY(index);
            var stack = inventory.getStack(index);
            context.fill(cx, cy, cx + CELL, cy + CELL, hover == index && !stack.isEmpty() ? HOVER : SLOT_EDGE);
            context.fill(cx + 1, cy + 1, cx + CELL - 1, cy + CELL - 1, SLOT);
            if (stack.isEmpty()) continue;
            context.drawItem(stack, cx + 1, cy + 1);
            context.drawItemInSlot(font, stack, cx + 1, cy + 1);
        }
        if (hover >= 0 && !inventory.getStack(hover).isEmpty())
            context.drawItemTooltip(font, inventory.getStack(hover), mouseX, mouseY);
    }

    /**
     * Returns true when the click was used. A slot click selects where the next pick goes (the first empty
     * slot of that grid, since samples stay packed); a right-click clears that sample.
     */
    boolean mouseClicked(
            double mouseX,
            double mouseY,
            int button,
            TransportHubPayload.LandingView s,
            @Nullable PlayerInventory inventory) {
        if (contains(mouseX, mouseY)) {
            int index = inventoryAt(mouseX, mouseY);
            if (button == 0
                    && index >= 0
                    && inventory != null
                    && !inventory.getStack(index).isEmpty()) {
                if (cooldown > 0) return true;
                boolean returning = selected >= SLOTS;
                int size = samples(s, returning).size(), at = selected % SLOTS;
                sender.sample(selected, index);
                cooldown = 8;
                // Appending moves on to the next free slot so several samples can be added in a row.
                if (at >= size && at < SLOTS - 1) selected = (returning ? SLOTS : 0) + Math.min(size + 1, SLOTS - 1);
            }
            return true;
        }
        int slot = slotAt(mouseX, mouseY);
        if (slot < 0) {
            // A click anywhere else closes the picker and still reaches the button or map under it.
            close();
            return false;
        }
        var list = samples(s, slot >= SLOTS);
        int index = slot % SLOTS, base = slot - index;
        if (button == 1) {
            if (index < list.size() && cooldown == 0) {
                sender.sample(slot, -1);
                cooldown = 8;
            }
            return true;
        }
        int target = base + Math.min(index, Math.min(list.size(), SLOTS - 1));
        selected = selected == target ? -1 : target;
        return true;
    }
}
