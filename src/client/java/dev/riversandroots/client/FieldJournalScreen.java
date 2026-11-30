package dev.riversandroots.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

/** A local, paginated view of the server's field notes and restoration progress. */
public final class FieldJournalScreen extends Screen {
    private final List<String> sourcePages;
    private final List<List<OrderedText>> pages = new ArrayList<>();
    private int page;
    private int left, top, panelWidth, panelHeight;
    private ButtonWidget previous, next;

    public FieldJournalScreen(String title, List<String> pages) {
        super(Text.literal(title));
        this.sourcePages = List.copyOf(pages);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(620, Math.max(240, width - 24));
        panelHeight = Math.min(420, Math.max(160, height - 24));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        int linesPerPage = Math.max(4, (panelHeight - 108) / 12);
        pages.clear();
        for (String text : sourcePages) {
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(text), panelWidth - 48);
            if (lines.isEmpty()) lines = List.of(OrderedText.EMPTY);
            for (int offset = 0; offset < lines.size(); offset += linesPerPage) {
                pages.add(List.copyOf(lines.subList(offset, Math.min(lines.size(), offset + linesPerPage))));
            }
        }
        if (pages.isEmpty())
            pages.add(List.of(Text.literal("Use the survey staff beside a river to begin your field notes.")
                    .asOrderedText()));
        page = MathHelper.clamp(page, 0, pages.size() - 1);
        int buttonY = top + panelHeight - 34;
        previous = addDrawableChild(ButtonWidget.builder(Text.literal("Previous"), button -> turn(-1))
                .dimensions(left + 16, buttonY, 86, 20)
                .build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Close"), button -> close())
                .dimensions(left + panelWidth / 2 - 35, buttonY, 70, 20)
                .build());
        next = addDrawableChild(ButtonWidget.builder(Text.literal("Next"), button -> turn(1))
                .dimensions(left + panelWidth - 102, buttonY, 86, 20)
                .build());
        updateButtons();
    }

    private void turn(int direction) {
        page = MathHelper.clamp(page + direction, 0, pages.size() - 1);
        updateButtons();
    }

    private void updateButtons() {
        previous.active = page > 0;
        next.active = page + 1 < pages.size();
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(left - 3, top - 3, left + panelWidth + 3, top + panelHeight + 3, 0xFF183D35);
        context.fill(left, top, left + panelWidth, top + panelHeight, 0xFFF0EBD7);
        context.fill(left, top, left + 7, top + panelHeight, 0xFF78917A);
        context.fill(left + 18, top + 41, left + panelWidth - 18, top + 42, 0xFFADB397);
        context.fill(left + 18, top + panelHeight - 46, left + panelWidth - 18, top + panelHeight - 45, 0xFFADB397);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(title.getString(), panelWidth - 122),
                left + 22,
                top + 18,
                0xFF234B3B,
                false);
        String counter = (page + 1) + " / " + pages.size();
        context.drawText(
                textRenderer,
                counter,
                left + panelWidth - 22 - textRenderer.getWidth(counter),
                top + 18,
                0xFF60755A,
                false);
        List<OrderedText> lines = pages.get(page);
        for (int i = 0; i < lines.size(); i++) {
            context.drawText(
                    textRenderer, lines.get(i), left + 24, top + 54 + i * 12, i == 0 ? 0xFF234B3B : 0xFF343B30, false);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            turn(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
            turn(1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
