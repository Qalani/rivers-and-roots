package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.TransportStopSearch;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * A searchable drop-down list of stops under one of the hub's A/B buttons. Typing filters the list; arrows and
 * Enter, the wheel and clicks choose. The entries are rebuilt from the latest hub snapshot every frame.
 */
final class StopDropdown {
    /** One selectable stop: its two lines, a status bar colour and an optional right-hand tag. */
    record Entry(
            BlockPos pos,
            String label,
            String detail,
            int accent,
            int detailColor,
            String tag,
            int tagColor,
            String keywords) {}

    private static final int ROW = 21, FIELD = 16, PAD = 3, MAX_ROWS = 8;
    private static final int PANEL = 0xFC142F32, EDGE = 0xFFFFD77D, ROW_FILL = 0xFF1C3D3F, ROW_HOVER = 0xFF294942;
    private static final int ROW_CURSOR = 0xFF335D59, INK = 0xFFF2EDD9, NOTE = 0xFFFFDF8C, DIM = 0xFF7F978F;

    private final TextRenderer font;
    private final Supplier<List<Entry>> source;
    private final Consumer<BlockPos> onPick;
    private final String empty;
    private final TextFieldWidget field;
    private final int x, y, width, bottomLimit;

    @Nullable
    private final BlockPos current;

    private List<Entry> shown = List.of();
    private int total, cursor, offset, rows = 1;

    StopDropdown(
            TextRenderer font,
            int x,
            int y,
            int width,
            int bottomLimit,
            String placeholder,
            String empty,
            @Nullable BlockPos current,
            Supplier<List<Entry>> source,
            Consumer<BlockPos> onPick) {
        this.font = font;
        this.x = x;
        this.y = y;
        this.width = width;
        this.bottomLimit = bottomLimit;
        this.empty = empty;
        this.current = current;
        this.source = source;
        this.onPick = onPick;
        field = new TextFieldWidget(font, x + PAD, y + PAD, width - PAD * 2, FIELD, Text.literal("Search"));
        field.setMaxLength(48);
        field.setPlaceholder(Text.literal(placeholder));
        field.setFocused(true);
        field.setChangedListener(text -> {
            cursor = offset = 0;
            refresh();
        });
        refresh();
        // Start with the current choice under the cursor, so Enter keeps it and the arrows move from it.
        for (int i = 0; i < shown.size(); i++)
            if (shown.get(i).pos().equals(current)) {
                cursor = i;
                offset = Math.max(0, i - rows + 1);
            }
    }

    private void refresh() {
        List<Entry> all = source.get();
        total = all.size();
        shown = TransportStopSearch.filter(all, field.getText(), Entry::label, Entry::keywords);
        int listTop = y + PAD + FIELD + PAD;
        rows = Math.clamp((bottomLimit - listTop - PAD) / ROW, 1, MAX_ROWS);
        cursor = Math.clamp(cursor, 0, Math.max(0, shown.size() - 1));
        offset = Math.clamp(offset, 0, Math.max(0, shown.size() - rows));
    }

    private int listTop() {
        return y + PAD + FIELD + PAD;
    }

    private int visibleRows() {
        return Math.max(1, Math.min(rows, shown.size()));
    }

    int bottom() {
        return listTop() + visibleRows() * ROW + PAD;
    }

    boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < bottom();
    }

    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < x + PAD || mouseX >= x + width - PAD || mouseY < listTop()) return -1;
        int row = (int) (mouseY - listTop()) / ROW;
        if (row >= visibleRows() || (mouseY - listTop()) % ROW >= ROW - 1) return -1;
        int index = offset + row;
        return index < shown.size() ? index : -1;
    }

    void render(DrawContext context, int mouseX, int mouseY, float delta) {
        refresh();
        int bottom = bottom();
        context.fill(x, y, x + width, bottom, PANEL);
        context.drawBorder(x, y, width, bottom - y, 0xFF619496);
        context.fill(x, y, x + width, y + 1, EDGE);
        field.render(context, mouseX, mouseY, delta);
        int listTop = listTop(), hover = rowAt(mouseX, mouseY);
        if (shown.isEmpty()) {
            String text = total == 0 ? empty : "No stop matches \"" + field.getText() + "\"";
            var lines = font.wrapLines(Text.literal(text), width - PAD * 2 - 4);
            for (int i = 0; i < Math.min(2, lines.size()); i++)
                context.drawText(font, lines.get(i), x + PAD + 2, listTop + 2 + i * 9, DIM, false);
            return;
        }
        int textWidth = width - PAD * 2 - (shown.size() > rows ? 10 : 7);
        for (int row = 0; row < visibleRows(); row++) {
            int index = offset + row, top = listTop + row * ROW;
            if (index >= shown.size()) break;
            Entry entry = shown.get(index);
            boolean chosen = entry.pos().equals(current);
            int left = x + PAD, right = x + width - PAD - (shown.size() > rows ? 4 : 0);
            context.fill(
                    left,
                    top,
                    right,
                    top + ROW - 1,
                    index == cursor ? ROW_CURSOR : index == hover ? ROW_HOVER : ROW_FILL);
            context.fill(left, top, left + 2, top + ROW - 1, entry.accent());
            int tagWidth = entry.tag().isEmpty() ? 0 : font.getWidth(entry.tag()) + 4;
            context.drawText(
                    font,
                    font.trimToWidth(entry.label(), textWidth - tagWidth),
                    left + 5,
                    top + 2,
                    chosen ? NOTE : INK,
                    false);
            if (tagWidth > 0)
                context.drawText(font, entry.tag(), right - tagWidth + 1, top + 2, entry.tagColor(), false);
            context.drawText(
                    font, font.trimToWidth(entry.detail(), textWidth), left + 5, top + 11, entry.detailColor(), false);
        }
        if (shown.size() > rows) {
            int track = rows * ROW - 1, thumb = Math.max(6, track * rows / shown.size());
            int at = (track - thumb) * offset / Math.max(1, shown.size() - rows);
            int barX = x + width - PAD - 3;
            context.fill(barX, listTop, barX + 2, listTop + track, 0xFF355145);
            context.fill(barX, listTop + at, barX + 2, listTop + at + thumb, 0xFF9DBB9A);
        }
    }

    /** Hover text for the row under the mouse, or null. */
    @Nullable
    String tooltip(int mouseX, int mouseY) {
        int index = rowAt(mouseX, mouseY);
        if (index < 0) return null;
        var entry = shown.get(index);
        return entry.label() + "\n" + entry.detail() + "\nX " + entry.pos().getX() + " · Y "
                + entry.pos().getY() + " · Z " + entry.pos().getZ();
    }

    /** True if the click was used; a pick is reported through the callback. */
    boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!contains(mouseX, mouseY)) return false;
        if (field.isMouseOver(mouseX, mouseY)) {
            if (button == 1) field.setText("");
            else field.mouseClicked(mouseX, mouseY, button);
            field.setFocused(true);
            return true;
        }
        int index = rowAt(mouseX, mouseY);
        if (index >= 0 && button == 0) onPick.accept(shown.get(index).pos());
        return true;
    }

    void scroll(double vertical) {
        if (vertical == 0) return;
        offset = Math.clamp(offset - (int) Math.signum(vertical), 0, Math.max(0, shown.size() - rows));
        cursor = Math.clamp(cursor, offset, Math.max(offset, Math.min(shown.size() - 1, offset + rows - 1)));
    }

    /** Arrow keys move, Enter picks, everything else types into the search field. Escape is the screen's. */
    boolean keyPressed(int key, int scan, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_PAGE_UP, GLFW.GLFW_KEY_PAGE_DOWN -> {
                if (shown.isEmpty()) return true;
                int step = key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN ? rows : 1;
                boolean up = key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_PAGE_UP;
                cursor = Math.clamp(cursor + (up ? -step : step), 0, shown.size() - 1);
                if (cursor < offset) offset = cursor;
                else if (cursor >= offset + rows) offset = cursor - rows + 1;
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (!shown.isEmpty()) onPick.accept(shown.get(cursor).pos());
                return true;
            }
            default -> {
                field.keyPressed(key, scan, modifiers);
                return true;
            }
        }
    }

    boolean charTyped(char chr, int modifiers) {
        return field.charTyped(chr, modifiers);
    }
}
