package dev.riversandroots.client;

import dev.riversandroots.fishery.RiverDeliveryScreenHandler;
import dev.riversandroots.network.LandingNamePayload;
import dev.riversandroots.network.LandingRoutePayload;
import dev.riversandroots.network.RenameLandingPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

/** Small cargo inventory with the route's current real-world status visible above it. */
public final class RiverDeliveryScreen extends HandledScreen<RiverDeliveryScreenHandler> {
    private ButtonWidget pause, returnHome, clearRoute, faceWater, returnCargo, nextRoute;
    private ButtonWidget saveName;
    private TextFieldWidget nameField;
    private String savedName;
    private boolean pendingName;
    private int nameFeedbackTicks;
    private String nameFeedback = "Clear the name and save to get a generated one.";
    private boolean lastNameAccepted = true;
    private String destinationName = "";
    // The name can arrive just before this screen exists; it is kept by menu sync ID until then.
    private static LandingRoutePayload pendingRoute;

    public RiverDeliveryScreen(RiverDeliveryScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        backgroundWidth = 300;
        backgroundHeight = 236;
        playerInventoryTitleX = 35;
        playerInventoryTitleY = 142;
        savedName = title.getString();
        if (pendingRoute != null && pendingRoute.syncId() == handler.syncId)
            destinationName = pendingRoute.destinationName();
        pendingRoute = null;
    }

    @Override
    protected void init() {
        super.init();
        String editing = nameField == null ? savedName : nameField.getText();
        nameField = new TextFieldWidget(
                textRenderer, x + 14, y + 3, 157, 15, Text.literal(handler.land() ? "Depot name" : "Landing name"));
        nameField.setMaxLength(RenameLandingPayload.MAX_NAME_LENGTH);
        nameField.setText(editing);
        nameField.setPlaceholder(Text.literal("Save empty for a generated name"));
        nameField.setTooltip(Tooltip.of(Text.literal((handler.land() ? "Depot" : "Landing")
                + " name, up to 48 characters. Clear it and save to get a generated name.")));
        nameField.setChangedListener(value -> updateButtons());
        addDrawableChild(nameField);
        saveName = addDrawableChild(ButtonWidget.builder(Text.literal("Save"), button -> saveLandingName())
                .dimensions(x + 176, y + 3, 40, 15)
                .build());
        pause = button(0, 14, 44, "pause");
        returnHome = button(1, 61, 45, "return_short");
        clearRoute = button(2, 109, 40, "clear_short");
        faceWater = button(3, 152, 64, "face_water");
        nextRoute = button(RiverDeliveryScreenHandler.NEXT_ROUTE, 220, 66, "next_route");
        returnCargo = ButtonWidget.builder(Text.translatable("delivery.riversandroots.return_off"), pressed -> {
                    if (client != null && client.interactionManager != null)
                        client.interactionManager.clickButton(handler.syncId, 4);
                })
                .dimensions(
                        x + RiverDeliveryScreenHandler.FILTER_X - 3,
                        y + RiverDeliveryScreenHandler.RETURN_FILTER_Y + 40,
                        60,
                        16)
                .build();
        returnCargo.setTooltip(Tooltip.of(Text.translatable("delivery.riversandroots.return_toggle_hint")));
        addDrawableChild(returnCargo);
        updateButtons();
    }

    private ButtonWidget button(int action, int left, int width, String key) {
        ButtonWidget button = ButtonWidget.builder(Text.translatable("delivery.riversandroots." + key), pressed -> {
                    if (client != null && client.interactionManager != null)
                        client.interactionManager.clickButton(handler.syncId, action);
                })
                .dimensions(x + left, y + 61, width, 18)
                .build();
        button.setTooltip(Tooltip.of(Text.translatable("delivery.riversandroots." + key + "_hint")));
        return addDrawableChild(button);
    }

    @Override
    protected void handledScreenTick() {
        super.handledScreenTick();
        if (nameFeedbackTicks > 0) nameFeedbackTicks--;
        updateButtons();
    }

    private void updateButtons() {
        if (pause == null) return;
        pause.setMessage(Text.translatable(
                handler.paused() ? "delivery.riversandroots.resume" : "delivery.riversandroots.pause"));
        returnHome.active = handler.hasBoat() && handler.routeLength() > 0;
        clearRoute.active = handler.destination() != null || handler.boatCount() > 0;
        returnCargo.setMessage(Text.translatable(
                handler.returnCargoEnabled()
                        ? "delivery.riversandroots.return_on"
                        : "delivery.riversandroots.return_off"));
        faceWater.active = handler.canRotateLanding();
        nextRoute.setMessage(Text.literal("Route " + (handler.route() + 1) + " of " + handler.routeSlots() + " ▸"));
        nextRoute.active = handler.routeSlots() > 1;
        nextRoute.setTooltip(Tooltip.of(Text.literal("This " + (handler.land() ? "depot" : "landing")
                + " runs one route per berth: "
                + handler.routeSlots() + " now, up to "
                + dev.riversandroots.fishery.RiverDeliveryLandingBlockEntity.MAX_ROUTES
                + ". Each " + (handler.land() ? "Hitching Post" : "Fishery Dock")
                + " opens another. Every route has its own "
                + "destination, samples and " + (handler.land() ? "wagons" : "skiffs")
                + "; link them at a Transport Hub. "
                + handler.linkedRoutes() + " linked, " + handler.allBoats() + " " + (handler.land() ? "wagon" : "skiff")
                + (handler.allBoats() == 1 ? "" : "s") + " in all. Click to show the next route.")));
        faceWater.setMessage(Text.translatable(
                handler.land() ? "delivery.riversandroots.face_ground" : "delivery.riversandroots.face_water"));
        faceWater.setTooltip(
                Tooltip.of(Text.literal("Copper arrow: " + handler.facing().asString() + ". ")
                        .append(Text.translatable(
                                handler.land()
                                        ? "delivery.riversandroots.face_ground_hint"
                                        : "delivery.riversandroots.face_water_hint"))));
        saveName.active = !pendingName && !nameField.getText().equals(savedName);
        saveName.setMessage(Text.literal(
                pendingName ? "..." : nameFeedbackTicks > 0 ? (lastNameAccepted ? "Saved" : "Retry") : "Save"));
        saveName.setTooltip(Tooltip.of(Text.literal(nameFeedback)));
    }

    private void saveLandingName() {
        if (pendingName || nameField.getText().equals(savedName)) return;
        pendingName = true;
        ClientPlayNetworking.send(new RenameLandingPayload(handler.syncId, nameField.getText()));
        updateButtons();
    }

    /** The linked destination's name, applied to the matching open menu only. */
    public static void acceptRoute(LandingRoutePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.currentScreen instanceof RiverDeliveryScreen screen && screen.handler.syncId == payload.syncId())
            screen.destinationName = payload.destinationName();
        else pendingRoute = payload;
    }

    /** Applied on the client thread; an acknowledgement cannot affect a different open menu. */
    public static void acceptName(LandingNamePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof RiverDeliveryScreen screen) || screen.handler.syncId != payload.syncId())
            return;
        boolean replaceInput = screen.pendingName || screen.nameField.getText().equals(screen.savedName);
        screen.savedName = payload.name();
        screen.pendingName = false;
        screen.nameFeedback = payload.message();
        screen.lastNameAccepted = payload.accepted();
        screen.nameFeedbackTicks = 70;
        if (payload.accepted() && replaceInput) screen.nameField.setText(payload.name());
        screen.updateButtons();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (nameField != null
                && nameField.isFocused()
                && keyCode != GLFW.GLFW_KEY_ESCAPE
                && keyCode != GLFW.GLFW_KEY_TAB) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                saveLandingName();
                return true;
            }
            nameField.keyPressed(keyCode, scanCode, modifiers);
            // Text input keeps inventory/hotbar shortcuts from closing the menu or moving cargo.
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        panel(context, x, y, backgroundWidth, backgroundHeight, 0xFF84734F, 0xFF304B3E);
        panel(context, x + 12, y + 19, 276, 41, 0xFF66836B, 0xFF233D33);
        panel(context, x + 226, y + 80, 62, 126, 0xFF66836B, 0xFF233D33);
        for (int row = 0; row < 3; row++)
            for (int column = 0; column < 9; column++) {
                slot(context, 35 + column * 18, 82 + row * 18, false);
                slot(context, 35 + column * 18, 154 + row * 18, false);
            }
        for (int column = 0; column < 9; column++) slot(context, 35 + column * 18, 212, false);
        for (int i = 0; i < 6; i++) {
            int left = RiverDeliveryScreenHandler.FILTER_X + (i % 3) * 18;
            slot(context, left, RiverDeliveryScreenHandler.FILTER_Y + (i / 3) * 18, true);
            slot(context, left, RiverDeliveryScreenHandler.RETURN_FILTER_Y + (i / 3) * 18, true);
        }
        int length = handler.routeLength();
        context.fill(x + 14, y + 58, x + 286, y + 60, 0xFF1D3028);
        if (length > 0) {
            int width = MathHelper.clamp(Math.round(272F * handler.travelIndex() / length), 0, 272);
            context.fill(x + 14, y + 58, x + 14 + width, y + 60, handler.paused() ? 0xFFC7B177 : 0xFF9AC6AA);
        }
    }

    private static void panel(DrawContext context, int left, int top, int width, int height, int edge, int inside) {
        context.fill(left, top, left + width, top + height, edge);
        context.fill(left + 1, top + 1, left + width - 1, top + height - 1, inside);
    }

    private void slot(DrawContext context, int left, int top, boolean ghost) {
        int outer = ghost ? 0xFFC2B17C : 0xFF1B2B23;
        panel(context, x + left - 1, y + top - 1, 18, 18, outer, ghost ? 0xFF3F5947 : 0xFF718271);
        context.fill(x + left, y + top, x + left + 16, y + top + 1, 0xFF9AA78B);
    }

    @Override
    protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        Text status = Text.translatable(DeliveryText.status(handler.statusId(), handler.land()));
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(
                        (handler.routeSlots() > 1 ? "Route " + (handler.route() + 1) + " · " : "") + status.getString(),
                        268),
                16,
                23,
                handler.paused() ? 0xE7D195 : 0xD4E8D5,
                false);
        // The reason and next step stay visible, not only in a tooltip.
        String hint = Text.translatable(DeliveryText.hint(handler.statusId(), handler.land()))
                .getString();
        context.drawText(textRenderer, textRenderer.trimToWidth(hint, 268), 16, 34, 0xAFCCBD, false);
        BlockPos destination = handler.destination();
        // Name the destination the same way the hub does; coordinates remain for unnamed or unseen landings.
        Text target = destination == null
                ? Text.translatable("delivery.riversandroots.destination_none")
                : destinationName.isEmpty()
                        ? Text.translatable(
                                "delivery.riversandroots.destination",
                                destination.getX(),
                                destination.getY(),
                                destination.getZ())
                        : Text.translatable("delivery.riversandroots.destination_named", destinationName);
        String destinationLine = target.getString()
                + (handler.routeChangePending()
                        ? " · "
                                + Text.translatable("delivery.riversandroots.route_change_pending")
                                        .getString()
                        : "");
        context.drawText(textRenderer, textRenderer.trimToWidth(destinationLine, 268), 16, 46, 0xD6DCC1, false);
        context.drawText(
                textRenderer,
                Text.translatable("delivery.riversandroots.send_label"),
                RiverDeliveryScreenHandler.FILTER_X - 2,
                RiverDeliveryScreenHandler.FILTER_Y - 10,
                0xD7E0C8,
                false);
        context.drawText(
                textRenderer,
                Text.translatable("delivery.riversandroots.return_label"),
                RiverDeliveryScreenHandler.FILTER_X - 2,
                RiverDeliveryScreenHandler.RETURN_FILTER_Y - 10,
                0xD7E0C8,
                false);
        context.drawText(
                textRenderer, playerInventoryTitle, playerInventoryTitleX, playerInventoryTitleY, 0xD7E0C8, false);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        drawMouseoverTooltip(context, mouseX, mouseY);
        int gridLeft = x + RiverDeliveryScreenHandler.FILTER_X, gridRight = gridLeft + 54;
        boolean overSamples = mouseX >= gridLeft
                && mouseX < gridRight
                && (mouseY >= y + RiverDeliveryScreenHandler.FILTER_Y
                                && mouseY < y + RiverDeliveryScreenHandler.FILTER_Y + 36
                        || mouseY >= y + RiverDeliveryScreenHandler.RETURN_FILTER_Y
                                && mouseY < y + RiverDeliveryScreenHandler.RETURN_FILTER_Y + 36);
        if (overSamples && (focusedSlot == null || !focusedSlot.hasStack()))
            context.drawOrderedTooltip(
                    textRenderer,
                    textRenderer.wrapLines(Text.translatable("delivery.riversandroots.filter_hint"), 220),
                    mouseX,
                    mouseY);
        if (mouseX >= x + 14 && mouseX < x + 286 && mouseY >= y + 21 && mouseY < y + 44)
            context.drawTooltip(
                    textRenderer,
                    Text.translatable(DeliveryText.status(handler.statusId(), handler.land()))
                            .append("\n")
                            .append(Text.translatable(DeliveryText.hint(handler.statusId(), handler.land())))
                            .append("\n")
                            .append(Text.translatable(
                                    "delivery.riversandroots.fleet_hint",
                                    handler.boatCount(),
                                    handler.berthCount(),
                                    handler.routeRange())),
                    mouseX,
                    mouseY);
    }
}
