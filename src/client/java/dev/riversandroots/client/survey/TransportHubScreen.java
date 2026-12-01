package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.TransportRoutePicker.Key;
import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.restoration.SurveyCameraRig;
import java.util.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** Route selection beside the shared survey camera; server snapshots own route and berth eligibility. */
public final class TransportHubScreen extends Screen {
    private record Choice(Key key, boolean reverse) {}

    private final TransportHubPayload opening;
    private final SurveyCameraInput cameraInput = new SurveyCameraInput(TransportCameraController::view, this::updated);
    private BlockPos source, destination;
    private UUID boat;
    private int sideX, sideWidth, hotbar = -1, outboundSample = -1, returnSample = -1, cooldown;
    private boolean fleet, editingReturn;
    private String selectionNotice = "", lastServerNotice = "";
    private int serverNoticeTicks;
    private List<Choice> choices = List.of();
    private UUID choiceSession;
    private int choiceOffset, choiceCursor, popupX, popupY, popupWidth, popupRows;
    private Key hoveredRoute;
    private int cargoLinesTop = -1, cargoLinesBottom = -1;
    /** Landing status id: a route change or release is waiting for the fleet to come home. */
    private static final int SWITCHING_AFTER_TRIP = 25;

    private ButtonWidget routesTab,
            fleetTab,
            sourceButton,
            destinationButton,
            link,
            focus,
            boatButton,
            assign,
            sample,
            filter,
            clearFilter,
            pause,
            back,
            clear,
            outboundDirection,
            returnDirection,
            returnCargo;

    public TransportHubScreen(TransportHubPayload payload) {
        super(Text.literal("Transport Hub"));
        opening = payload;
    }

    @Override
    protected void init() {
        boolean initialView = !TransportCameraController.isActive();
        closeChoices();
        sideWidth = Math.clamp(width * 35 / 100, 152, 250);
        sideX = width - sideWidth - 8;
        int x = sideX + 8, w = sideWidth - 16, half = (w - 4) / 2;
        routesTab = button("Routes", x, 48, half, 16, () -> {
            fleet = false;
            updated();
        });
        fleetTab = button("Fleet", x + half + 4, 48, w - half - 4, 16, () -> {
            fleet = true;
            updated();
        });
        sourceButton = button("Source", x, 70, w, 18, this::cycleSource);
        destinationButton = button("Destination", x, 92, w, 18, this::cycleDestination);
        boatButton = button("Choose skiff", x, 92, w, 18, this::cycleBoat);
        link = button("Link route", x, 114, half, 18, () -> send(TransportActionPayload.LINK));
        assign = button("Assign skiff", x, 114, half, 18, () -> send(TransportActionPayload.ASSIGN));
        focus = button("Focus", x + half + 4, 114, w - half - 4, 18, () -> {
            var selected = fleet ? selectedSource() : selectedDestination();
            if (fleet && selectedBoat() != null)
                TransportCameraController.focus(
                        BlockPos.ofFloored(selectedBoat().pos()));
            else if (selected != null) TransportCameraController.focus(selected.pos());
        });
        outboundDirection = button("A → B", x, 136, half, 18, () -> editDirection(false));
        returnDirection = button("B → A", x + half + 4, 136, w - half - 4, 18, () -> editDirection(true));
        sample = button("Sample: any", x, 158, w, 18, this::cycleSample);
        sample.setTooltip(Tooltip.of(Text.literal(
                "Choose a sample from your hotbar. Selecting a filter never consumes or moves the item.")));
        filter = button("Add sample", x, 180, half, 18, () -> send(filterAction()));
        clearFilter = button("Any cargo", x + half + 4, 180, w - half - 4, 18, () -> {
            hotbar = -1;
            send(filterAction());
        });
        returnCargo = button("Return cargo: Off", x, 202, w, 18, () -> {
            var selected = selectedSource();
            if (selected != null)
                send(
                        selected.returnCargoEnabled()
                                ? TransportActionPayload.DISABLE_RETURN
                                : TransportActionPayload.ENABLE_RETURN);
        });
        pause = button("Pause", x, 180, half, 18, () -> send(TransportActionPayload.PAUSE));
        back = button("Return", x + half + 4, 180, w - half - 4, 18, () -> send(TransportActionPayload.RETURN));
        back.setTooltip(
                Tooltip.of(
                        Text.literal(
                                "Bring the source fleet home with cargo still aboard. Items already handed to a worker remain with that worker.")));
        clear = button("Clear route & release", x, 202, w, 18, () -> send(TransportActionPayload.CLEAR));
        clear.setTooltip(Tooltip.of(Text.literal(
                "Releases the route and its boats. Boats that are away finish their trip and unload first.")));
        button("Close", width - 70, 14, 54, 18, this::close);
        TransportCameraController.begin(client, this, opening);
        if (TransportCameraController.view() != null)
            TransportCameraController.view()
                    .framing(viewport(), client.options.getFov().getValue(), initialView);
        cameraInput.addButtons(this::addDrawableChild, sideX);
        updated();
    }

    private ButtonWidget button(String label, int x, int y, int w, int h, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), unused -> action.run())
                .dimensions(x, y, w, h)
                .build());
    }

    public SurveyCameraRig.Viewport viewport() {
        return new SurveyCameraRig.Viewport(width, height, 8, 42, Math.max(32, sideX - 5), Math.max(80, height - 42));
    }

    @Nullable
    public BlockPos sourcePosition() {
        return source;
    }

    @Nullable
    public BlockPos destinationPosition() {
        return destination;
    }

    private List<TransportHubPayload.LandingView> landings() {
        var data = TransportCameraController.data();
        return data == null ? List.of() : data.landings();
    }

    @Nullable
    private TransportHubPayload.LandingView landing(@Nullable BlockPos pos) {
        return landings().stream().filter(l -> l.pos().equals(pos)).findFirst().orElse(null);
    }

    @Nullable
    private TransportHubPayload.LandingView selectedSource() {
        return landing(source);
    }

    @Nullable
    private TransportHubPayload.LandingView selectedDestination() {
        return landing(destination);
    }

    @Nullable
    private TransportHubPayload.AssignmentView assignment(TransportHubPayload.BoatView boat) {
        var s = selectedSource();
        if (s == null) return null;
        return boat.assignments().stream()
                .filter(a -> a.source().equals(s.pos()) && a.sourceGeneration().equals(s.generation()))
                .findFirst()
                .orElse(null);
    }

    private List<TransportHubPayload.BoatView> candidates() {
        var data = TransportCameraController.data();
        if (data == null || source == null) return List.of();
        return data.boats().stream()
                .filter(b -> assignment(b) != null || b.assigned() && b.owner().equals(source))
                .sorted(Comparator.<TransportHubPayload.BoatView>comparingInt(b -> {
                            var a = assignment(b);
                            return a != null && a.eligible() ? 0 : b.assigned() ? 1 : 2;
                        })
                        .thenComparingDouble(b -> b.pos().squaredDistanceTo(source.toCenterPos())))
                .toList();
    }

    @Nullable
    private TransportHubPayload.BoatView selectedBoat() {
        return candidates().stream()
                .filter(b -> b.id().equals(boat))
                .findFirst()
                .orElse(null);
    }

    public void updated() {
        cameraInput.refreshButtons();
        if (sourceButton == null) return;
        var list = landings();
        if (selectedSource() == null)
            source = list.isEmpty() ? null : list.getFirst().pos();
        if (Objects.equals(source, destination) || selectedDestination() == null) {
            var s = selectedSource();
            destination = s != null && s.hasDestination() && !s.destination().equals(source)
                    ? s.destination()
                    : list.stream()
                            .filter(l -> !l.pos().equals(source))
                            .map(TransportHubPayload.LandingView::pos)
                            .findFirst()
                            .orElse(null);
        }
        if (selectedBoat() == null)
            boat = candidates().isEmpty() ? null : candidates().getFirst().id();
        var s = selectedSource();
        var d = selectedDestination();
        var b = selectedBoat();
        routesTab.active = fleet;
        fleetTab.active = !fleet;
        sourceButton.setMessage(Text.literal(shortLabel("A", s)));
        destinationButton.setMessage(Text.literal(shortLabel("B", d)));
        sourceButton.setTooltip(Tooltip.of(Text.literal(landingDetails(s)
                + (s == null
                        ? ""
                        : "\n" + cargoSummary(s) + "\n"
                                + Text.translatable("delivery.riversandroots.status." + s.status())
                                        .getString() + "\n" + statusHint(s))
                + "\nA is the fleet's home landing. Click to cycle; click a map marker to choose it.")));
        destinationButton.setTooltip(
                Tooltip.of(
                        Text.literal(
                                landingDetails(d)
                                        + "\nClick to cycle; Shift-click a marker to choose a destination. Click a route line to choose both.")));
        sourceButton.active = !list.isEmpty();
        destinationButton.active = list.size() > 1;
        destinationButton.visible = !fleet;
        link.visible = !fleet;
        sample.visible = !fleet;
        filter.visible = !fleet;
        clearFilter.visible = !fleet;
        outboundDirection.visible = returnDirection.visible = returnCargo.visible = !fleet;
        pause.visible = back.visible = clear.visible = fleet;
        boatButton.visible = fleet;
        assign.visible = fleet;
        boatButton.setMessage(Text.literal(
                b == null
                        ? "No skiff beside this dock"
                        : trim((b.assigned() ? "Assigned: " : "Skiff: ") + b.name(), sideWidth - 26)));
        boatButton.active = !candidates().isEmpty();
        if (b != null)
            boatButton.setTooltip(Tooltip.of(Text.literal(b.name() + "\n" + fleetMessage(b) + "\nSpeed "
                    + roman(b.speedTier()) + " · Capacity " + roman(b.capacityTier()))));
        boolean savedPair =
                s != null && d != null && s.hasDestination() && s.destination().equals(d.pos());
        // The button says what a click would do: nothing, keep the saved route, change it, or link one.
        boolean switching = s != null && s.status() == SWITCHING_AFTER_TRIP;
        link.setMessage(Text.literal(
                savedPair
                        ? switching ? "Keep route" : "Linked"
                        : s != null && s.hasDestination() ? "Change route" : "Link route"));
        link.active = cooldown == 0 && s != null && d != null && (!savedPair || switching);
        link.setTooltip(
                Tooltip.of(
                        Text.literal(
                                savedPair && !switching
                                        ? "This is " + name(s)
                                                + "'s saved route. Choose another destination to change it."
                                        : savedPair
                                                ? "Cancel the pending change or release and keep this route."
                                                : s != null && !s.canClear()
                                                        ? "Save the selected direction. Boats that are away finish their current trip first, then switch."
                                                        : "Save the selected direction. Route lines are previews until you link one.")));
        // Keep rejected candidates actionable so the server can explain the exact current obstacle.
        assign.active = cooldown == 0 && s != null && b != null;
        assign.setTooltip(Tooltip.of(Text.literal(
                b == null
                        ? "Launch a Transport Skiff in front of this landing and seat a River Crew. A landing with a route takes it on by itself."
                        : assignmentMessage(b))));
        focus.active = fleet ? b != null : d != null;
        filter.active = cooldown == 0 && savedPair && hotbar >= 0;
        clearFilter.active = cooldown == 0 && savedPair;
        sample.active = savedPair;
        outboundDirection.active = savedPair && editingReturn;
        returnDirection.active = savedPair && !editingReturn;
        outboundDirection.setTooltip(Tooltip.of(Text.literal(
                s == null
                        ? "Choose the landings and link a route first."
                        : "Outbound: " + name(s) + " → " + name(d) + "\nCargo: " + s.filter()
                                + "\nSet the goods loaded at A.")));
        returnDirection.setTooltip(Tooltip.of(Text.literal(
                s == null
                        ? "Choose the landings and link a route first."
                        : "Return: " + name(d) + " → " + name(s) + "\nCargo: " + s.returnFilter() + "\n"
                                + (s.returnCargoEnabled()
                                        ? "Return loading is enabled."
                                        : "Enable Return cargo to collect these goods at B."))));
        returnCargo.active = cooldown == 0 && savedPair;
        returnCargo.setMessage(Text.literal("Return cargo: " + (s != null && s.returnCargoEnabled() ? "On" : "Off")));
        returnCargo.setTooltip(Tooltip.of(Text.literal(
                savedPair
                        ? "The same skiff unloads at B, collects B's matching supplies, then brings them to A. Set a separate filter with B → A. Changes apply to the next round trip. Goods just delivered are not immediately sent back."
                        : "Link A and B first. Each saved route has independent outbound and return cargo choices.")));
        String filterHelp = !savedPair
                ? "Link the selected landings first."
                : hotbar < 0
                        ? "Click Sample to pick an item from your hotbar first."
                        : "Add this sample to " + (editingReturn ? "B → A" : "A → B")
                                + ", alongside any already saved (up to six). Changes apply to the next round trip. The sample stays in your hotbar.";
        filter.setTooltip(Tooltip.of(Text.literal(filterHelp)));
        clearFilter.setTooltip(Tooltip.of(Text.literal(
                !savedPair
                        ? filterHelp
                        : "Allow any available cargo on " + (editingReturn ? "B → A" : "A → B")
                                + " on the next round trip. The other direction keeps its own filter.")));
        pause.active = cooldown == 0 && s != null;
        back.active = cooldown == 0 && s != null && s.assigned() > 0;
        clear.active = cooldown == 0 && s != null && (s.hasDestination() || s.assigned() > 0);
        pause.setMessage(Text.literal(s != null && s.paused() ? "Resume" : "Pause"));
        String item = hotbar < 0 || client.player == null
                ? ""
                : client.player.getInventory().getStack(hotbar).getName().getString();
        sample.setMessage(
                Text.literal(trim(item.isEmpty() ? "Sample: click to pick" : "Sample: " + item, sideWidth - 26)));
        sample.setTooltip(Tooltip.of(Text.literal((editingReturn ? "Editing B → A" : "Editing A → B")
                + (s == null ? "" : "\nSaved: " + (editingReturn ? s.returnFilter() : s.filter()))
                + "\nClick to step through the items in your hotbar, then Add sample. The sample is not consumed."
                + "\nEdit or remove individual samples in the home landing's menu.")));
        var data = TransportCameraController.data();
        if (data != null && !data.notice().equals(lastServerNotice)) {
            lastServerNotice = data.notice();
            serverNoticeTicks = 80;
        }
        if (!choices.isEmpty()
                && (data == null
                        || !data.session().equals(choiceSession)
                        || choices.stream().anyMatch(c -> !valid(c)))) closeChoices();
    }

    private String assignmentMessage(TransportHubPayload.BoatView b) {
        var a = assignment(b);
        return a != null
                ? a.message()
                : b.assigned()
                        ? "Already assigned to this landing."
                        : "Move the skiff within four blocks of a free berth.";
    }

    private String statusHint(TransportHubPayload.LandingView landing) {
        return Text.translatable("delivery.riversandroots.status_hint." + landing.status())
                .getString();
    }

    private String cargoSummary(TransportHubPayload.LandingView landing) {
        return "A → B: " + landing.filter() + "\nB → A: "
                + (landing.returnCargoEnabled() ? landing.returnFilter() : "Off (" + landing.returnFilter() + ")");
    }

    private int filterAction() {
        return editingReturn ? TransportActionPayload.RETURN_FILTER : TransportActionPayload.FILTER;
    }

    private void editDirection(boolean returning) {
        if (editingReturn) returnSample = hotbar;
        else outboundSample = hotbar;
        editingReturn = returning;
        hotbar = returning ? returnSample : outboundSample;
        updated();
    }

    private String fleetMessage(TransportHubPayload.BoatView boat) {
        var source = selectedSource();
        if (source != null && boat.assigned() && boat.owner().equals(source.pos()))
            return Text.translatable("delivery.riversandroots.status." + source.status())
                            .getString() + ". " + statusHint(source);
        return assignmentMessage(boat);
    }

    private String overviewNotice(TransportHubPayload data) {
        if (!TransportCameraController.viewNotice().isBlank()) return TransportCameraController.viewNotice();
        if (!selectionNotice.isBlank()) return selectionNotice;
        if (serverNoticeTicks > 0 && !data.notice().isBlank()) return data.notice();
        if (data.landings().size() < 2)
            return "Routes join Delivery Landings. Place two landings in the river with their copper arrows facing open water. The Transport Hub is their planning desk.";
        if (data.candidates().isEmpty() && data.routePlanning())
            return "Finding routes from the landing entrances. Connections appear as soon as they are found.";
        if (data.candidates().isEmpty())
            return "No connected route found yet. Check both landing arrows face clear water at the same height, explore the river, then press R to refresh.";
        // A linked route's status and next step are in the side panel; the map stays clear.
        if (data.landings().stream().anyMatch(TransportHubPayload.LandingView::hasDestination)) return "";
        if (!TransportWorldOverlay.hasVisibleRoutes())
            return "Routes are available outside this view. Use Home or Focus to find the landings, or explore any unloaded river terrain.";
        return "Click a blue route line to select it (it turns gold), then Link route. A is the fleet's home; B is where it delivers. Staff both landings with a River Crew.";
    }

    private String shortLabel(String prefix, @Nullable TransportHubPayload.LandingView l) {
        return l == null ? prefix + ": none" : trim(prefix + " " + name(l), sideWidth - 26);
    }

    private String name(@Nullable TransportHubPayload.LandingView l) {
        return l == null ? "Missing landing" : (landings().indexOf(l) + 1) + ": " + l.name();
    }

    private String landingDetails(@Nullable TransportHubPayload.LandingView l) {
        return l == null
                ? "No landing selected"
                : name(l) + "\nX " + l.pos().getX() + " · Y " + l.pos().getY() + " · Z "
                        + l.pos().getZ();
    }

    private String trim(String value, int width) {
        return textRenderer.trimToWidth(value, Math.max(20, width));
    }

    private void selectSource(BlockPos position) {
        source = position;
        boat = null;
        editingReturn = false;
        hotbar = outboundSample = returnSample = -1;
        selectionNotice = "";
        closeChoices();
        var s = selectedSource();
        destination = s != null && s.hasDestination() ? s.destination() : null;
        updated();
    }

    private void cycleSource() {
        var list = landings();
        if (list.isEmpty()) return;
        int i = list.indexOf(selectedSource());
        selectSource(list.get((i + 1) % list.size()).pos());
        TransportCameraController.focus(source);
    }

    private void cycleDestination() {
        var list = landings().stream().filter(l -> !l.pos().equals(source)).toList();
        if (list.isEmpty()) return;
        int i = list.indexOf(selectedDestination());
        destination = list.get((i + 1) % list.size()).pos();
        selectionNotice = "";
        updated();
    }

    private void cycleBoat() {
        var list = candidates();
        if (list.isEmpty()) return;
        int i = list.indexOf(selectedBoat());
        boat = list.get((i + 1) % list.size()).id();
        updated();
    }

    private void cycleSample() {
        if (client.player == null) return;
        for (int n = 0; n < 10; n++) {
            hotbar = hotbar >= 8 ? -1 : hotbar + 1;
            if (hotbar < 0 || !client.player.getInventory().getStack(hotbar).isEmpty()) break;
        }
        updated();
    }

    private void send(int action) {
        if (cooldown > 0) return;
        selectionNotice = "";
        closeChoices();
        TransportCameraController.send(action, selectedSource(), selectedDestination(), selectedBoat(), hotbar);
        cooldown = 10;
        updated();
    }

    @Override
    public void tick() {
        if (cooldown > 0 && --cooldown == 0) updated();
        if (serverNoticeTicks > 0) serverNoticeTicks--;
        cameraInput.tick(choices.isEmpty() && client != null && client.isWindowFocused());
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {}

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        var data = TransportCameraController.data();
        if (data == null) return;
        int noticeY = SurveyCameraInput.noticeY(sideX), noticeWidth = Math.max(60, sideX - 26);
        String notice = overviewNotice(data);
        var lines =
                notice.isBlank() ? List.<OrderedText>of() : textRenderer.wrapLines(Text.literal(notice), noticeWidth);
        int count = Math.min(3, lines.size());
        // Without a notice, routes are selectable right up to the camera buttons.
        int mapTop = count == 0 ? noticeY - 4 : noticeY + 2 + count * 10;
        if (choices.isEmpty()) {
            hoveredRoute = null;
            if (inMap(mouseX, mouseY) && mouseY > mapTop) {
                var hits = TransportWorldOverlay.hits(mouseX, mouseY);
                if (!hits.isEmpty()) hoveredRoute = hits.getFirst().key();
            }
        }
        context.fill(8, 8, width - 8, 38, 0xEE142F32);
        context.fill(8, 8, 11, 38, 0xFF79DAD4);
        context.drawText(textRenderer, "TRANSPORT HUB", 17, 14, 0xFFF2EDD9, false);
        var s = selectedSource();
        // Counts only: the selected route's own status is in the side panel.
        int linked = 0, attention = 0;
        for (var landing : data.landings())
            if (landing.hasDestination()) {
                linked++;
                if (statusColor(landing.status()) == SurveyBeaverSites.UNSUITABLE_COLOR) attention++;
            }
        String status = data.routePlanning()
                ? "Finding routes " + data.routesChecked() + "/" + data.routesTotal() + " · "
                        + count(data.candidates().size(), "route") + " ready"
                : count(data.landings().size(), "landing") + " · "
                        + count(data.candidates().size(), "possible route");
        if (linked > 0) status += " · " + linked + " linked";
        status = trim(status, width - 100);
        context.drawText(textRenderer, status, 17, 26, 0xFFB2D3C9, false);
        if (attention > 0)
            context.drawText(
                    textRenderer,
                    trim(
                            " · " + attention + (attention == 1 ? " needs" : " need") + " attention",
                            width - 100 - textRenderer.getWidth(status)),
                    17 + textRenderer.getWidth(status),
                    26,
                    SurveyBeaverSites.UNSUITABLE_COLOR,
                    false);
        context.fill(sideX, 43, width - 8, height - 8, 0xEE142F32);
        context.fill(sideX, 43, sideX + 2, height - 8, 0xFF619496);
        var viewport = viewport();
        context.enableScissor(
                (int) viewport.left(), (int) viewport.top(), (int) viewport.right(), (int) viewport.bottom());
        TransportWorldOverlay.drawRoutes(context, selectedRoute(), previewRoute());
        TransportWorldOverlay.Marker hoveredMarker = null;
        for (var marker : TransportWorldOverlay.markers()) {
            int x = (int) marker.x(), y = (int) marker.y();
            boolean home = marker.pos().equals(source),
                    away = !home && marker.pos().equals(destination);
            int color = SurveyHighlightPalette.alpha(
                    home
                            ? SurveyHighlightPalette.WARM_GLOW
                            : away ? SurveyHighlightPalette.AMBER : SurveyHighlightPalette.BLUE,
                    255);
            context.fill(x - 8, y - 7, x + 9, y + 8, 0xDD102829);
            if (home || away) {
                // The same A and B as the side panel, tied to the map.
                context.drawBorder(x - 8, y - 7, 17, 15, color);
                context.fill(x - 5, y - 17, x + 6, y - 7, color);
                context.drawText(textRenderer, home ? "A" : "B", x - 2, y - 16, 0xFF142F32, false);
            }
            context.drawCenteredTextWithShadow(textRenderer, Integer.toString(marker.number()), x, y - 3, color);
            var landing = landing(marker.pos());
            if (landing != null && landing.hasDestination())
                context.fill(x + 5, y - 5, x + 8, y - 2, statusColor(landing.status()));
            if (Math.hypot(mouseX - x, mouseY - y) < 12) hoveredMarker = marker;
        }
        if (count > 0) {
            context.fill(12, noticeY - 3, sideX - 9, noticeY + 1 + count * 10, 0xB8142D27);
            for (int i = 0; i < count; i++)
                context.drawText(textRenderer, lines.get(i), 16, noticeY + i * 10, 0xFFE3D096, false);
        }
        context.disableScissor();
        if (fleet) {
            var b = selectedBoat();
            String heading = b == null
                    ? "No nearby skiff"
                    : (b.crew() ? "Crew aboard" : "No crew") + " · " + b.cargo() + " items";
            context.drawText(textRenderer, trim(heading, sideWidth - 22), sideX + 10, 138, 0xFFB2D3C9, false);
            String reason = b == null ? "Place a skiff within four blocks of a free berth." : fleetMessage(b);
            var details = textRenderer.wrapLines(Text.literal(reason), sideWidth - 22);
            for (int i = 0; i < Math.min(3, details.size()); i++)
                context.drawText(textRenderer, details.get(i), sideX + 10, 150 + i * 10, 0xFFE3D096, false);
        }
        cargoLinesTop = cargoLinesBottom = -1;
        if (s != null) renderRouteStatus(context, s, 226, height - 10);
        context.fill(8, height - 41, sideX - 5, height - 8, 0xCF142D27);
        context.drawText(
                textRenderer, trim(SurveyCameraInput.HELP_PAN, sideX - 22), 12, height - 37, 0xFFF2EDD9, false);
        context.drawText(
                textRenderer, trim(SurveyCameraInput.HELP_ZOOM, sideX - 22), 12, height - 26, 0xFFB2D3C9, false);
        context.drawText(
                textRenderer, trim(SurveyCameraInput.HELP_ORBIT, sideX - 22), 12, height - 15, 0xFFB2D3C9, false);
        super.render(context, mouseX, mouseY, delta);
        if (!choices.isEmpty()) {
            renderChoices(context, mouseX, mouseY);
            return;
        }
        if (count > 0
                && mouseX >= 12
                && mouseX < sideX - 8
                && mouseY >= noticeY - 3
                && mouseY <= noticeY + 1 + count * 10)
            context.drawTooltip(textRenderer, Text.literal(notice), mouseX, mouseY);
        else if (s != null && mouseX > sideX && mouseY >= cargoLinesTop && mouseY < cargoLinesBottom)
            context.drawTooltip(textRenderer, Text.literal(cargoSummary(s)), mouseX, mouseY);
        else if (hoveredMarker != null && inMap(mouseX, mouseY))
            context.drawTooltip(
                    textRenderer, Text.literal(landingDetails(landing(hoveredMarker.pos()))), mouseX, mouseY);
        else if (hoveredRoute != null && inMap(mouseX, mouseY)) {
            var hits = TransportWorldOverlay.hits(mouseX, mouseY);
            var route = currentRoute(hoveredRoute);
            if (route != null)
                context.drawTooltip(
                        textRenderer,
                        Text.literal(
                                hits.size() > 1
                                        ? "Click to choose from " + hits.size() + " routes on this stretch"
                                        : name(landing(route.start())) + " ↔ " + name(landing(route.end())) + "\n"
                                                + route.steps() + " water blocks · click to choose direction"),
                        mouseX,
                        mouseY);
        }
        if (mouseX >= 12 && mouseX < width - 78 && mouseY >= 24 && mouseY <= 38)
            context.drawTooltip(
                    textRenderer,
                    Text.literal(data.routesChecked() + " / " + data.routesTotal() + " landing pairs checked\n"
                            + data.candidates().size() + " feasible routes · "
                            + data.boats().size() + " nearby skiffs"
                            + (s == null
                                    ? ""
                                    : "\n" + name(s) + " · " + s.assigned() + "/" + s.berths() + " boats · " + s.range()
                                            + " water steps\n" + cargoSummary(s) + "\n"
                                            + Text.translatable("delivery.riversandroots.status." + s.status())
                                                    .getString())),
                    mouseX,
                    mouseY);
        if (fleet && selectedBoat() != null && mouseX > sideX && mouseY >= 136 && mouseY < 177)
            context.drawTooltip(textRenderer, Text.literal(fleetMessage(selectedBoat())), mouseX, mouseY);
    }

    @Nullable
    private TransportHubPayload.RouteView currentRoute(Key key) {
        var data = TransportCameraController.data();
        return data == null
                ? null
                : data.candidates().stream()
                        .filter(r -> TransportWorldOverlay.key(r).equals(key))
                        .findFirst()
                        .orElse(null);
    }

    /** The route under the cursor, or the one a direction chooser is pointing at. */
    @Nullable
    private Key previewRoute() {
        if (!choices.isEmpty()) return choices.get(choiceCursor).key();
        return hoveredRoute != null && currentRoute(hoveredRoute) != null ? hoveredRoute : null;
    }

    /** The physical line joining the selected A and B, in either direction. */
    @Nullable
    private Key selectedRoute() {
        var data = TransportCameraController.data();
        if (data == null) return null;
        return data.candidates().stream()
                .filter(r -> r.start().equals(source) && r.end().equals(destination)
                        || r.end().equals(source) && r.start().equals(destination))
                .map(TransportWorldOverlay::key)
                .findFirst()
                .orElse(null);
    }

    private boolean valid(Choice choice) {
        var r = currentRoute(choice.key());
        return r != null && (choice.reverse() ? r.reverseAllowed() : r.forwardAllowed());
    }

    private BlockPos choiceFrom(Choice c) {
        var r = currentRoute(c.key());
        return r == null ? BlockPos.ORIGIN : c.reverse() ? r.end() : r.start();
    }

    private BlockPos choiceTo(Choice c) {
        var r = currentRoute(c.key());
        return r == null ? BlockPos.ORIGIN : c.reverse() ? r.start() : r.end();
    }

    private void openChoices(double x, double y) {
        List<Choice> options = new ArrayList<>();
        for (var hit : TransportWorldOverlay.hits(x, y)) {
            var route = currentRoute(hit.key());
            if (route == null) continue;
            if (route.forwardAllowed()) options.add(new Choice(hit.key(), false));
            if (route.reverseAllowed()) options.add(new Choice(hit.key(), true));
        }
        if (options.isEmpty()) return;
        options.sort(Comparator.<Choice>comparingInt(c -> choiceFrom(c).equals(source) ? 0 : 1)
                .thenComparing(c -> name(landing(choiceFrom(c))))
                .thenComparing(c -> name(landing(choiceTo(c)))));
        if (options.size() == 1) {
            selectChoice(options.getFirst());
            return;
        }
        choices = List.copyOf(options);
        choiceOffset = choiceCursor = 0;
        choiceSession = TransportCameraController.data().session();
        cameraInput.clear();
        var v = viewport();
        popupWidth = Math.min(280, (int) (v.right() - v.left()) - 4);
        popupRows = Math.min(choices.size(), Math.clamp((int) (v.bottom() - v.top() - 42) / 26, 1, 6));
        popupX = Math.clamp((int) x - popupWidth / 2, (int) v.left() + 2, (int) v.right() - popupWidth - 2);
        popupY = Math.clamp((int) y - 18, (int) v.top() + 2, (int) v.bottom() - popupHeight() - 2);
    }

    private int popupHeight() {
        return 22 + popupRows * 26 + 18;
    }

    private boolean inPopup(double x, double y) {
        return x >= popupX && x < popupX + popupWidth && y >= popupY && y < popupY + popupHeight();
    }

    private int choiceAt(double x, double y) {
        if (x < popupX + 2 || x >= popupX + popupWidth - 2 || y < popupY + 22 || y >= popupY + 22 + popupRows * 26)
            return -1;
        int index = choiceOffset + (int) (y - popupY - 22) / 26;
        return index < choices.size() ? index : -1;
    }

    private void renderChoices(DrawContext context, int mouseX, int mouseY) {
        context.fill(popupX, popupY, popupX + popupWidth, popupY + popupHeight(), 0xFC142F32);
        context.fill(popupX, popupY, popupX + popupWidth, popupY + 2, 0xFFFFD77D);
        context.drawText(
                textRenderer, trim("Choose direction", popupWidth - 23), popupX + 5, popupY + 8, 0xFFFFDF8C, false);
        context.drawText(textRenderer, "×", popupX + popupWidth - 12, popupY + 8, 0xFFEAE7DB, false);
        for (int row = 0; row < popupRows; row++) {
            int index = choiceOffset + row;
            if (index >= choices.size()) break;
            Choice choice = choices.get(index);
            int y = popupY + 22 + row * 26;
            boolean selected = index == choiceCursor;
            context.fill(popupX + 3, y, popupX + popupWidth - 3, y + 25, selected ? 0xFF335D59 : 0xFF1C3D3F);
            context.drawText(
                    textRenderer,
                    trim(name(landing(choiceFrom(choice))) + " →", popupWidth - 13),
                    popupX + 6,
                    y + 3,
                    selected ? 0xFFFFDF8C : 0xFFF0EBDA,
                    false);
            var route = currentRoute(choice.key());
            String suffix = route == null ? "" : " · " + route.steps() + " blocks";
            context.drawText(
                    textRenderer,
                    trim(name(landing(choiceTo(choice))) + suffix, popupWidth - 13),
                    popupX + 6,
                    y + 14,
                    0xFFB2D3C9,
                    false);
        }
        int foot = popupY + 22 + popupRows * 26;
        context.drawText(textRenderer, "<", popupX + 6, foot + 5, choiceOffset > 0 ? 0xFFFFDF8C : 0xFF64837C, false);
        context.drawCenteredTextWithShadow(
                textRenderer,
                (choiceOffset + 1) + "–" + Math.min(choices.size(), choiceOffset + popupRows) + " / " + choices.size(),
                popupX + popupWidth / 2,
                foot + 5,
                0xFFB2D3C9);
        context.drawText(
                textRenderer,
                ">",
                popupX + popupWidth - 12,
                foot + 5,
                choiceOffset + popupRows < choices.size() ? 0xFFFFDF8C : 0xFF64837C,
                false);
        int hover = choiceAt(mouseX, mouseY);
        if (hover >= 0) {
            Choice c = choices.get(hover);
            var r = currentRoute(c.key());
            context.drawTooltip(
                    textRenderer,
                    Text.literal(name(landing(choiceFrom(c))) + " → " + name(landing(choiceTo(c)))
                            + (r == null ? "" : "\n" + r.steps() + " connected water blocks")
                            + "\nSelect, then click Link route to save."),
                    mouseX,
                    mouseY);
        }
    }

    private void selectChoice(Choice choice) {
        if (!valid(choice)) {
            closeChoices();
            return;
        }
        source = choiceFrom(choice);
        destination = choiceTo(choice);
        boat = null;
        fleet = false;
        editingReturn = false;
        hotbar = outboundSample = returnSample = -1;
        closeChoices();
        selectionNotice = "Selected " + name(selectedSource()) + " → " + name(selectedDestination())
                + ". Click Link route to save.";
        updated();
    }

    private void closeChoices() {
        choices = List.of();
        choiceSession = null;
        choiceOffset = choiceCursor = 0;
        hoveredRoute = null;
    }

    private void scrollChoices(int amount) {
        choiceOffset = Math.clamp(choiceOffset + amount, 0, Math.max(0, choices.size() - popupRows));
        choiceCursor =
                Math.clamp(choiceCursor, choiceOffset, Math.min(choices.size() - 1, choiceOffset + popupRows - 1));
    }

    private static String count(int amount, String noun) {
        return amount + " " + noun + (amount == 1 ? "" : "s");
    }

    /** The Survey Table's suitability colours: working, waiting or needs setup, and needs attention. */
    private static int statusColor(int status) {
        return switch (status) {
            case 6, 7, 8, 9, 10, 23 -> SurveyBeaverSites.SUITABLE_COLOR;
            case 1, 4, 5, 11, 12, 14, 18, 19, 21, 22 -> SurveyBeaverSites.UNSUITABLE_COLOR;
            case 3, 16, 25, 26 -> SurveyHighlightPalette.alpha(SurveyHighlightPalette.BLUE, 255);
            default -> SurveyBeaverSites.NEEDS_RESTORATION_COLOR;
        };
    }

    /**
     * Saved cargo sits directly under the cargo buttons, then the route's status and what to do about it,
     * wrapped into whatever height is left. A short panel keeps the status line first.
     */
    private void renderRouteStatus(DrawContext context, TransportHubPayload.LandingView s, int top, int bottom) {
        int x = sideX + 10, textWidth = sideWidth - 22, room = Math.max(0, (bottom - top + 1) / 10);
        List<String> cargo = fleet
                ? List.of()
                : List.of(
                        "A → B: " + s.filter(),
                        "B → A: " + (s.returnCargoEnabled() ? s.returnFilter() : "Off (" + s.returnFilter() + ")"));
        String status = Text.translatable("delivery.riversandroots.status." + s.status())
                .getString();
        boolean cargoFirst = room >= cargo.size() + 2;
        int y = top;
        if (cargoFirst && !cargo.isEmpty()) {
            cargoLinesTop = y;
            for (int i = 0; i < cargo.size(); i++, y += 10)
                context.drawText(
                        textRenderer,
                        trim(cargo.get(i), textWidth),
                        x,
                        y,
                        (i == 1) == editingReturn ? 0xFFE3D096 : 0xFFB2D3C9,
                        false);
            cargoLinesBottom = y;
            context.fill(x, y + 2, x + textWidth, y + 3, 0x66619496);
            y += 6;
        }
        if (y + 9 > bottom) return;
        int color = statusColor(s.status());
        context.fill(x, y, x + 3, y + 8, color);
        context.drawText(textRenderer, trim(status, textWidth - 6), x + 6, y, color, false);
        y += 11;
        int reserved = cargoFirst ? 0 : cargo.size() * 10;
        for (var line : textRenderer.wrapLines(Text.literal(statusHint(s)), textWidth)) {
            if (y + 9 + reserved > bottom) break;
            context.drawText(textRenderer, line, x, y, 0xFFB2D3C9, false);
            y += 10;
        }
        if (!cargoFirst && !cargo.isEmpty()) {
            cargoLinesTop = y;
            for (int i = 0; i < cargo.size() && y + 9 <= bottom; i++, y += 10)
                context.drawText(textRenderer, trim(cargo.get(i), textWidth), x, y, 0xFFE3D096, false);
            cargoLinesBottom = y;
        }
    }

    private static String roman(int tier) {
        return switch (tier) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            default -> "Base";
        };
    }

    private boolean inMap(double x, double y) {
        var v = viewport();
        return x >= v.left() && x < v.right() && y >= v.top() && y < v.bottom();
    }

    @Override
    public void mouseMoved(double x, double y) {
        super.mouseMoved(x, y);
        if (!choices.isEmpty()) {
            int index = choiceAt(x, y);
            if (index >= 0) choiceCursor = index;
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!choices.isEmpty()) {
            if (!inPopup(x, y) || y < popupY + 22 && x >= popupX + popupWidth - 20) {
                closeChoices();
                return true;
            }
            int index = choiceAt(x, y);
            if (button == 0 && index >= 0) selectChoice(choices.get(index));
            else if (y >= popupY + 22 + popupRows * 26)
                scrollChoices(x < popupX + popupWidth / 2 ? -popupRows : popupRows);
            return true;
        }
        if (super.mouseClicked(x, y, button)) return true;
        return inMap(x, y) && cameraInput.beginDrag(button, x, y);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!choices.isEmpty()) return true;
        if (cameraInput.drag(button, dx, dy, height)) return true;
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (!choices.isEmpty()) return true;
        var released = cameraInput.release(button, x, y);
        if (!released.handled()) return super.mouseReleased(x, y, button);
        if (released.click() && inMap(x, y)) {
            var marker = TransportWorldOverlay.markers().stream()
                    .filter(m -> Math.hypot(m.x() - x, m.y() - y) < 14)
                    .min(Comparator.comparingDouble(m -> Math.hypot(m.x() - x, m.y() - y)))
                    .orElse(null);
            if (marker != null) {
                if (hasShiftDown() && !marker.pos().equals(source)) {
                    destination = marker.pos();
                    selectionNotice = "";
                    updated();
                } else selectSource(marker.pos());
            } else openChoices(x, y);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!choices.isEmpty()) {
            if (vertical != 0) scrollChoices(vertical > 0 ? -1 : 1);
            return true;
        }
        if (inMap(x, y) && cameraInput.zoom(vertical)) return true;
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (!choices.isEmpty()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                closeChoices();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                selectChoice(choices.get(choiceCursor));
                return true;
            }
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                choiceCursor = Math.clamp(choiceCursor + (key == GLFW.GLFW_KEY_UP ? -1 : 1), 0, choices.size() - 1);
                if (choiceCursor < choiceOffset) choiceOffset = choiceCursor;
                else if (choiceCursor >= choiceOffset + popupRows) choiceOffset = choiceCursor - popupRows + 1;
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (key == GLFW.GLFW_KEY_R) {
            send(TransportActionPayload.REFRESH);
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && source != null) {
            TransportCameraController.focus(source);
            return true;
        }
        if (cameraInput.keyPressed(key)) return true;
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scan, int modifiers) {
        if (cameraInput.keyReleased(key)) return true;
        return super.keyReleased(key, scan, modifiers);
    }

    @Override
    public void removed() {
        cameraInput.clear();
        closeChoices();
        TransportCameraController.removed(client, this);
        super.removed();
    }
}
