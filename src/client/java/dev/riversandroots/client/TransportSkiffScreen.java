package dev.riversandroots.client;

import dev.riversandroots.fishery.TransportSkiffModules;
import dev.riversandroots.fishery.TransportSkiffScreenHandler;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;

/**
 * Two cargo rows hold every slot a Capacity module can unlock, with locked ones marked; the two module sockets sit
 * to their right, beside the player's inventory.
 */
public final class TransportSkiffScreen extends HandledScreen<TransportSkiffScreenHandler> {
    public TransportSkiffScreen(TransportSkiffScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        backgroundWidth = 248;
        backgroundHeight = TransportSkiffScreenHandler.HOTBAR_TOP + 24;
        playerInventoryTitleX = 8;
        playerInventoryTitleY = TransportSkiffScreenHandler.PLAYER_TOP - 12;
    }

    @Override
    protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        panel(context, x, y, backgroundWidth, backgroundHeight, 0xFFAF8052, 0xFF234B50);
        panel(context, x + 178, y + 20, 62, 111, 0xFF547B78, 0xFF18383D);
        for (int index = 0; index < TransportSkiffScreenHandler.VISIBLE_CARGO; index++) {
            // Slots past the largest hold only appear while they still hold cargo from an older save.
            boolean unlockable = index < TransportSkiffModules.MAX_UNLOCKED_SLOTS;
            if (!unlockable && !handler.getSlot(index).hasStack()) continue;
            slot(
                    context,
                    8 + index % 9 * 18,
                    TransportSkiffScreenHandler.CARGO_TOP + index / 9 * 18,
                    index >= handler.availableCargoSlots(),
                    false);
        }
        slot(context, 202, 42, false, true);
        slot(context, 202, 96, false, true);
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                slot(context, 8 + col * 18, TransportSkiffScreenHandler.PLAYER_TOP + row * 18, false, false);
        for (int col = 0; col < 9; col++)
            slot(context, 8 + col * 18, TransportSkiffScreenHandler.HOTBAR_TOP, false, false);
    }

    private static void panel(DrawContext context, int left, int top, int width, int height, int edge, int inside) {
        context.fill(left, top, left + width, top + height, edge);
        context.fill(left + 1, top + 1, left + width - 1, top + height - 1, inside);
    }

    private void slot(DrawContext context, int left, int top, boolean locked, boolean module) {
        panel(
                context,
                x + left - 1,
                y + top - 1,
                18,
                18,
                module ? 0xFFD5A46C : 0xFF102E32,
                locked ? 0xFF1A3438 : module ? 0xFF567D7B : 0xFF759390);
        if (locked) {
            context.fill(x + left + 5, y + top + 7, x + left + 11, y + top + 12, 0xFF40595A);
            context.fill(x + left + 6, y + top + 4, x + left + 10, y + top + 8, 0xFF40595A);
        }
    }

    @Override
    protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        context.drawText(textRenderer, textRenderer.trimToWidth(title.getString(), 228), 8, 7, 0xF0E2BD, false);
        context.drawText(textRenderer, Text.translatable("transport.riversandroots.speed"), 183, 25, 0xE9D2AD, false);
        context.drawText(textRenderer, TransportSkiffModules.roman(handler.speedTier()), 184, 46, 0xBCD9DA, false);
        context.drawText(
                textRenderer,
                "×" + String.format(Locale.ROOT, "%.1f", TransportSkiffModules.speedMultiplier(handler.speedTier())),
                198,
                63,
                0xBCD9DA,
                false);
        context.drawText(
                textRenderer, Text.translatable("transport.riversandroots.capacity"), 183, 79, 0xE9D2AD, false);
        context.drawText(textRenderer, TransportSkiffModules.roman(handler.capacityTier()), 184, 100, 0xBCD9DA, false);
        context.drawText(
                textRenderer,
                handler.availableCargoSlots() + "/" + TransportSkiffModules.MAX_UNLOCKED_SLOTS,
                196,
                117,
                0xBCD9DA,
                false);
        context.drawText(
                textRenderer, playerInventoryTitle, playerInventoryTitleX, playerInventoryTitleY, 0xD1DFCE, false);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        drawMouseoverTooltip(context, mouseX, mouseY);
        // Preserve the real stack's name, components and tier effects on occupied sockets
        // and on recoverable overflow cargo instead of covering them with a panel hint.
        if (focusedSlot != null && focusedSlot.hasStack()) return;
        int localX = mouseX - x, localY = mouseY - y;
        int top = TransportSkiffScreenHandler.CARGO_TOP;
        if (localX >= 8 && localX < 170 && localY >= top && localY < top + 36) {
            int index = ((localY - top) / 18) * 9 + (localX - 8) / 18;
            if (index >= handler.availableCargoSlots() && index < TransportSkiffModules.MAX_UNLOCKED_SLOTS)
                context.drawTooltip(textRenderer, Text.translatable("transport.riversandroots.locked"), mouseX, mouseY);
        }
        if (localX >= 178 && localX < 240 && localY >= 20 && localY < 76)
            context.drawTooltip(textRenderer, Text.translatable("transport.riversandroots.speed_hint"), mouseX, mouseY);
        else if (localX >= 178 && localX < 240 && localY >= 76 && localY < 132)
            context.drawTooltip(
                    textRenderer,
                    Text.translatable(
                            "transport.riversandroots.capacity_effect",
                            handler.availableCargoSlots(),
                            handler.parcelLimit(),
                            TransportSkiffModules.STACK_LIMIT),
                    mouseX,
                    mouseY);
    }
}
