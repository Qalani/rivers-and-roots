package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.CarrierHutBlockEntity;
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

    /** One setup requirement: done, still needed, or not knowable yet. */
    private record Check(String label, int state, String detail) {}

    private static final int DONE = 1, NEEDED = 0, UNKNOWN = -1;
    private static final int ROW = 24, ROSTER_TOP = 104;
    private static final int INK = 0xFFF2EDD9, MUTED = 0xFFB2D3C9, DIM = 0xFF7F978F, NOTE = 0xFFE3D096;

    private final TransportHubPayload opening;
    private final SurveyCameraInput cameraInput = new SurveyCameraInput(TransportCameraController::view, this::updated);
    private BlockPos source, destination;
    private UUID boat;
    private int sideX, sideWidth, cooldown;
    private boolean fleet, cargo;
    private String selectionNotice = "", lastServerNotice = "";
    private int serverNoticeTicks;
    private List<Choice> choices = List.of();
    private UUID choiceSession;
    private int choiceOffset, choiceCursor, popupX, popupY, popupWidth, popupRows;
    private Key hoveredRoute;
    private int cargoLinesTop = -1, cargoLinesBottom = -1, checklistTop = -1, checklistBottom = -1;
    private int rosterOffset, rosterRows = 1, fleetTextTop = 226;
    /** Landing status id: a route change or release is waiting for the fleet to come home. */
    private static final int SWITCHING_AFTER_TRIP = 25;

    private ButtonWidget routesTab,
            cargoTab,
            fleetTab,
            sourceButton,
            routeButton,
            destinationButton,
            link,
            focus,
            assign,
            pause,
            back,
            clear,
            returnToggle;
    /** The Cargo tab: A's own Send and Bring back samples, shared with A's menu. */
    private HubCargoEditor cargoEditor;
    /** The open A or B picker, if any. */
    @Nullable
    private StopDropdown dropdown;

    private boolean dropdownForDestination;

    public TransportHubScreen(TransportHubPayload payload) {
        super(Text.literal("Transport Hub"));
        opening = payload;
    }

    @Override
    protected void init() {
        boolean initialView = !TransportCameraController.isActive();
        closeChoices();
        dropdown = null;
        sideWidth = Math.clamp(width * 35 / 100, 152, 250);
        sideX = width - sideWidth - 8;
        int x = sideX + 8, w = sideWidth - 16, half = (w - 4) / 2, third = (w - 8) / 3;
        cargoEditor = new HubCargoEditor(textRenderer, (sampleSlot, inventorySlot) -> {
            var s = selectedSource();
            if (s != null) TransportCameraController.sendSample(s, sampleSlot, inventorySlot);
        });
        routesTab = button("Routes", x, 48, third, 16, () -> showTab(false, false));
        cargoTab = button("Cargo", x + third + 4, 48, third, 16, () -> showTab(false, true));
        fleetTab = button("Fleet", x + 2 * third + 8, 48, w - 2 * third - 8, 16, () -> showTab(true, false));
        returnToggle = button("Bring back: Off", x, 176, w, 18, () -> {
            var s = selectedSource();
            if (s == null || cooldown > 0) return;
            // A's own setting, as in its menu: no destination is named.
            TransportCameraController.send(
                    s.returnCargoEnabled()
                            ? TransportActionPayload.DISABLE_RETURN
                            : TransportActionPayload.ENABLE_RETURN,
                    s,
                    null,
                    null,
                    -1);
            cooldown = 10;
            updated();
        });
        sourceButton = button("Source", x, 70, w, 18, () -> toggleDropdown(false));
        routeButton = button("Route", x + w - 56, 70, 56, 18, this::nextRoute);
        destinationButton = button("Destination", x, 92, w, 18, () -> toggleDropdown(true));
        link = button("Link route", x, 114, half, 18, () -> send(TransportActionPayload.LINK));
        assign = button("Assign skiff", x, 114, half, 18, () -> send(TransportActionPayload.ASSIGN));
        focus = button("Focus", x + half + 4, 114, w - half - 4, 18, () -> {
            var selected = fleet ? selectedSource() : selectedDestination();
            if (fleet && selectedBoat() != null)
                TransportCameraController.focus(
                        BlockPos.ofFloored(selectedBoat().pos()));
            else if (selected != null) TransportCameraController.focus(selected.pos());
        });
        pause = button("Pause", x, 180, half, 18, () -> send(TransportActionPayload.PAUSE));
        back = button("Return home", x + half + 4, 180, w - half - 4, 18, () -> send(TransportActionPayload.RETURN));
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

    private void showTab(boolean fleetTab, boolean cargoTab) {
        fleet = fleetTab;
        cargo = cargoTab;
        dropdown = null;
        cargoEditor.close();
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
                // The home fleet first, then nearby hulls that could join, then the rest.
                .sorted(Comparator.<TransportHubPayload.BoatView>comparingInt(b -> {
                            var a = assignment(b);
                            return home(b) ? 0 : a != null && a.eligible() ? 1 : 2;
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
        // B is always the same kind of stop as A: landings pair with landings and depots with depots.
        if (Objects.equals(source, destination)
                || selectedDestination() == null
                || !pairable(selectedSource(), selectedDestination()))
            destination = defaultDestination(selectedSource());
        if (selectedBoat() == null)
            boat = candidates().isEmpty() ? null : candidates().getFirst().id();
        var s = selectedSource();
        var d = selectedDestination();
        var b = selectedBoat();
        routesTab.active = fleet || cargo;
        cargoTab.active = !cargo;
        fleetTab.active = !fleet;
        sourceButton.setMessage(Text.literal(shortLabel("A", s) + " ▾"));
        destinationButton.setMessage(Text.literal(shortLabel("B", d) + " ▾"));
        sourceButton.setTooltip(Tooltip.of(Text.literal(landingDetails(s)
                + (s == null ? "" : "\n" + cargoSummary(s) + "\n" + statusText(s) + "\n" + statusHint(s))
                + "\nA is the fleet's home " + stop(s)
                + ". Click to pick from a searchable list, or click a map marker.")));
        destinationButton.setTooltip(
                Tooltip.of(
                        Text.literal(
                                landingDetails(d) + "\n"
                                        + (s != null && s.walk()
                                                ? "Coglings only carry to other Porter Huts within "
                                                        + CarrierHutBlockEntity.RANGE + " blocks."
                                                : land(s)
                                                        ? "Wagons only drive to other Wagon Depots."
                                                        : "Skiffs only sail to other Delivery Landings.")
                                        + "\nClick to pick from a searchable list, or Shift-click a marker. Click a route line to choose both.")));
        sourceButton.active = !list.isEmpty();
        boolean routes = s != null && s.routeSlots() > 1;
        routeButton.visible = routes;
        routeButton.active = cooldown == 0 && routes;
        sourceButton.setWidth(routes ? destinationButton.getWidth() - 60 : destinationButton.getWidth());
        if (routes) {
            routeButton.setMessage(Text.literal("Route " + (s.routeIndex() + 1) + "/" + s.routeSlots() + " ▸"));
            routeButton.setTooltip(Tooltip.of(Text.literal(name(s) + " runs up to " + s.routeSlots() + " routes"
                    + (s.walk()
                            ? ", each needing a Cogling of its own."
                            : ": one per berth, so each " + (land(s) ? "Hitching Post" : "Fishery Dock")
                                    + " opens another.")
                    + " Each has its own destination, cargo samples and switches; the panel shows route "
                    + (s.routeIndex() + 1) + ". Click to show the next.")));
        }
        destinationButton.active = !destinationOptions(s).isEmpty();
        destinationButton.visible = link.visible = !fleet && !cargo;
        pause.visible = back.visible = clear.visible = assign.visible = fleet;
        focus.visible = !cargo;
        returnToggle.visible = cargo;
        cargoEditor.layout(sideX + 10, 96, sideWidth - 22, sideX, height);
        returnToggle.setY(cargoEditor.toggleY());
        returnToggle.active = cooldown == 0 && s != null;
        returnToggle.setMessage(Text.literal("Bring back: " + (s != null && s.returnCargoEnabled() ? "On" : "Off")));
        returnToggle.setTooltip(Tooltip.of(Text.literal(
                "On: after unloading at B, the " + carrier(s) + " collect B's matching goods and bring them home to A."
                        + " Off: they come back empty. Applies from the next round trip.")));
        int linkInto = s != null && d != null ? linkRoute(s, d) : -1;
        boolean savedPair = s != null && d != null && s.routeTo(d.pos()) >= 0;
        // The button says what a click would do: nothing, keep the saved route, change it, or link one.
        boolean switching = s != null
                && s.status() == SWITCHING_AFTER_TRIP
                && s.routeTo(d == null ? null : d.pos()) == s.routeIndex();
        String which = s != null && s.routeSlots() > 1 && linkInto >= 0 ? " " + (linkInto + 1) : "";
        link.setMessage(Text.literal(
                savedPair
                        ? switching ? "Keep route" : "Linked" + which
                        : s != null && linkInto == s.routeIndex() && s.hasDestination()
                                ? "Change route" + which
                                : "Link route" + which));
        link.active = cooldown == 0 && pairable(s, d) && (!savedPair || switching);
        link.setTooltip(
                Tooltip.of(
                        Text.literal(
                                savedPair && !switching
                                        ? "This is " + name(s) + "'s route" + which
                                                + ". Choose another destination to add or change a route."
                                        : savedPair
                                                ? "Cancel the pending change or release and keep this route."
                                                : s != null && !s.canClear()
                                                        ? "Save the selected direction. Boats that are away finish their current trip first, then switch."
                                                        : "Save the selected direction. Route lines are previews until you link one.")));
        // Keep rejected candidates actionable so the server can explain the exact current obstacle.
        assign.active = cooldown == 0 && s != null && b != null && !home(b) && !s.walk();
        assign.setMessage(
                Text.literal(s != null && s.walk() ? "Hire at hut" : land(s) ? "Assign wagon" : "Assign skiff"));
        assign.setTooltip(Tooltip.of(Text.literal(
                s != null && s.walk()
                        ? "Coglings are hired at the hut itself: right-click " + s.name()
                                + " with a Cogling. Its menu can dismiss one."
                        : b == null
                                ? land(s)
                                        ? "Set a Cargo Wagon down in front of this depot and seat a Cogling. A depot with a route takes it on by itself."
                                        : "Launch a Transport Skiff in front of this landing and seat a Cogling. A landing with a route takes it on by itself."
                                : home(b)
                                        ? "This " + hull(s) + " already works " + name(s) + "'s route."
                                        : assignmentMessage(b))));
        focus.active = fleet ? b != null : d != null;
        focus.setTooltip(Tooltip.of(
                Text.literal(fleet ? "Centre the view on the selected " + hull(s) + "." : "Centre the view on B.")));
        pause.active = cooldown == 0 && s != null;
        back.active = cooldown == 0 && s != null && s.assigned() > 0;
        clear.active = cooldown == 0 && s != null && (s.hasDestination() || s.assigned() > 0 && !s.walk());
        back.setMessage(Text.literal(s != null && s.walk() ? "Recall Coglings" : "Return home"));
        clear.setMessage(Text.literal(s != null && s.walk() ? "Clear link" : "Clear route & release"));
        pause.setMessage(Text.literal(s != null && s.paused() ? "Resume" : "Pause"));
        layoutPanel();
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
                        ? "Already assigned to this " + stop(selectedSource()) + "."
                        : "Move the " + hull(selectedSource()) + " within four blocks of a free berth.";
    }

    private String statusHint(TransportHubPayload.LandingView landing) {
        if (landing.walk())
            return CarrierHutBlockEntity.Status.of(landing.status()).hint();
        return Text.translatable(dev.riversandroots.client.DeliveryText.hint(landing.status(), landing.land()))
                .getString();
    }

    private String cargoSummary(TransportHubPayload.LandingView landing) {
        return "A → B: " + landing.filter() + "\nB → A: "
                + (landing.returnCargoEnabled() ? landing.returnFilter() : "Off (" + landing.returnFilter() + ")");
    }

    private String fleetMessage(TransportHubPayload.BoatView boat) {
        var source = selectedSource();
        if (source != null && boat.assigned() && boat.owner().equals(source.pos()))
            return statusText(source) + ". " + statusHint(source);
        return assignmentMessage(boat);
    }

    private String overviewNotice(TransportHubPayload data) {
        if (!TransportCameraController.viewNotice().isBlank()) return TransportCameraController.viewNotice();
        if (!selectionNotice.isBlank()) return selectionNotice;
        if (serverNoticeTicks > 0 && !data.notice().isBlank()) return data.notice();
        boolean roads = data.landings().stream().anyMatch(TransportHubPayload.LandingView::land);
        if (data.landings().size() < 2)
            return "Routes join two Delivery Landings in the river, or two Wagon Depots on open ground, with their copper arrows facing the hull's berth. The Transport Hub is their planning desk.";
        if (data.candidates().isEmpty() && data.routePlanning())
            return "Finding routes from the stops' entrances. Connections appear as soon as they are found.";
        if (data.candidates().isEmpty())
            return roads
                    ? "No route found yet. Landings need clear water at the same height; depots need open ground between them that wagons can climb. Explore, then press R to refresh."
                    : "No connected route found yet. Check both landing arrows face clear water at the same height, explore the river, then press R to refresh.";
        // A linked route's status and next step are in the side panel; the map stays clear.
        if (data.landings().stream().anyMatch(TransportHubPayload.LandingView::hasDestination)) return "";
        if (!TransportWorldOverlay.hasVisibleRoutes())
            return "Routes are available outside this view. Use Home or Focus to find the landings, or explore any unloaded river terrain.";
        return roads
                ? "Click a blue river line or an amber road to select it (it turns gold), then Link route. A is the fleet's home; B is where it delivers. Staff both stops with a Cogling."
                : "Click a blue route line to select it (it turns gold), then Link route. A is the fleet's home; B is where it delivers. Staff both landings with a Cogling.";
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
        if (!position.equals(source) && cargoEditor != null) cargoEditor.close();
        source = position;
        boat = null;
        rosterOffset = 0;
        selectionNotice = "";
        closeChoices();
        var s = selectedSource();
        destination = s != null && s.hasDestination() ? s.destination() : null;
        updated();
    }

    /** Skiffs sail only between Delivery Landings; wagons drive only between Wagon Depots. */
    private static boolean pairable(
            @Nullable TransportHubPayload.LandingView from, @Nullable TransportHubPayload.LandingView to) {
        return from != null
                && to != null
                && !from.pos().equals(to.pos())
                && from.pairs(to)
                && (!from.walk() || withinWalk(from, to));
    }

    /** Coglings carry only to huts within reach; the server checks the footpath itself when linking. */
    private static boolean withinWalk(TransportHubPayload.LandingView from, TransportHubPayload.LandingView to) {
        double x = from.pos().getX() - to.pos().getX(),
                z = from.pos().getZ() - to.pos().getZ();
        return x * x + z * z <= CarrierHutBlockEntity.RANGE * (double) CarrierHutBlockEntity.RANGE
                && Math.abs(from.pos().getY() - to.pos().getY()) <= CarrierHutBlockEntity.RANGE_UP;
    }

    /**
     * Steps along a found route from A to that stop, in that direction; -2 when the line exists but is beyond A's
     * range that way, -1 when no route has been found.
     */
    private int routeSteps(TransportHubPayload.LandingView from, TransportHubPayload.LandingView to) {
        var data = TransportCameraController.data();
        if (data == null) return -1;
        int result = -1;
        for (var r : data.candidates()) {
            boolean forward = r.start().equals(from.pos()) && r.end().equals(to.pos());
            boolean reverse = r.end().equals(from.pos()) && r.start().equals(to.pos());
            if (forward && r.forwardAllowed() || reverse && r.reverseAllowed()) return r.steps();
            if (forward || reverse) result = -2;
        }
        return result;
    }

    /** Every stop A could deliver to: same kind only, found routes first (shortest first), then the nearest. */
    private List<TransportHubPayload.LandingView> destinationOptions(@Nullable TransportHubPayload.LandingView s) {
        if (s == null) return List.of();
        Map<BlockPos, Integer> steps = new HashMap<>();
        return landings().stream()
                .filter(l -> pairable(s, l))
                .sorted(Comparator.<TransportHubPayload.LandingView>comparingInt(l -> {
                            int found = steps.computeIfAbsent(l.pos(), unused -> routeSteps(s, l));
                            return found >= 0 ? found : Integer.MAX_VALUE;
                        })
                        .thenComparingDouble(l -> l.pos().getSquaredDistance(s.pos())))
                .toList();
    }

    /** The saved destination, or else the best same-kind option. */
    @Nullable
    private BlockPos defaultDestination(@Nullable TransportHubPayload.LandingView s) {
        if (s == null) return null;
        if (s.hasDestination() && !s.destination().equals(s.pos())) return s.destination();
        var options = destinationOptions(s);
        return options.isEmpty() ? null : options.getFirst().pos();
    }

    private static String keywords(TransportHubPayload.LandingView l) {
        return (l.walk()
                        ? "hut porter carrier cogling footpath walk"
                        : l.land() ? "depot wagon road overland" : "landing skiff river water")
                + (l.worker() ? " staffed" : " unstaffed")
                + (l.hasDestination() ? " linked" : " unlinked")
                + " " + l.pos().getX() + " " + l.pos().getY() + " " + l.pos().getZ();
    }

    private List<StopDropdown.Entry> sourceEntries() {
        List<StopDropdown.Entry> entries = new ArrayList<>();
        for (var l : landings()) {
            var to = l.hasDestination() ? landing(l.destination()) : null;
            int more = l.otherRoutes().size();
            String detail = (l.walk() ? "Hut · " : l.land() ? "Depot · " : "Landing · ")
                    + (!l.hasDestination()
                            ? more > 0 ? more + (more == 1 ? " route" : " routes") + " elsewhere" : "not linked"
                            : "→ " + (to == null ? "a stop out of view" : to.name()))
                    + (l.hasDestination() && more > 0 ? " +" + more + " more" : "");
            entries.add(new StopDropdown.Entry(
                    l.pos(),
                    name(l),
                    detail,
                    l.hasDestination() ? statusColor(l) : SurveyBeaverSites.NEEDS_RESTORATION_COLOR,
                    l.hasDestination() ? MUTED : DIM,
                    l.pos().equals(source) ? "A" : "",
                    NOTE,
                    keywords(l)));
        }
        return entries;
    }

    private List<StopDropdown.Entry> destinationEntries() {
        var s = selectedSource();
        var data = TransportCameraController.data();
        List<StopDropdown.Entry> entries = new ArrayList<>();
        if (s == null || data == null) return entries;
        for (var l : destinationOptions(s)) {
            int steps = routeSteps(s, l);
            int away = (int) Math.round(Math.sqrt(l.pos().getSquaredDistance(s.pos())));
            boolean shown = s.hasDestination() && s.destination().equals(l.pos());
            int savedRoute = s.routeTo(l.pos());
            boolean savedWalk = s.walk() && savedRoute >= 0;
            if (s.walk())
                steps = savedWalk ? Math.max(0, walkPath(s, savedRoute).size() - 1) : -1;
            String detail = s.walk()
                    ? savedWalk
                            ? "Footpath · " + steps + " steps"
                            : "Footpath checked when linked · " + away + " blocks away"
                    : steps >= 0
                            ? "Route found · " + steps + (s.land() ? " road steps" : " water blocks")
                            : steps == -2
                                    ? "Beyond A's range · " + away + " blocks away"
                                    : (data.routePlanning() ? "Still searching · " : "No route yet · ") + away
                                            + " blocks away";
            boolean saved = savedRoute >= 0;
            entries.add(new StopDropdown.Entry(
                    l.pos(),
                    name(l),
                    detail,
                    steps >= 0 || s.walk()
                            ? SurveyBeaverSites.SUITABLE_COLOR
                            : steps == -2
                                    ? SurveyBeaverSites.UNSUITABLE_COLOR
                                    : SurveyBeaverSites.NEEDS_RESTORATION_COLOR,
                    steps >= 0 ? MUTED : DIM,
                    saved ? s.routeSlots() > 1 && !shown ? "Route " + (savedRoute + 1) : "Linked" : "",
                    SurveyBeaverSites.SUITABLE_COLOR,
                    keywords(l)));
        }
        return entries;
    }

    /** Opens the A or B picker under its button, or closes it if it is already open. */
    private void toggleDropdown(boolean forDestination) {
        if (dropdown != null && dropdownForDestination == forDestination) {
            dropdown = null;
            return;
        }
        closeChoices();
        cameraInput.clear();
        var anchor = forDestination ? destinationButton : sourceButton;
        var s = selectedSource();
        String kind = land(s) ? "depots" : "landings";
        dropdownForDestination = forDestination;
        dropdown = new StopDropdown(
                textRenderer,
                anchor.getX(),
                anchor.getY() + anchor.getHeight() + 1,
                anchor.getWidth(),
                height - 10,
                forDestination
                        ? "Search " + kind + "…"
                        : "Search " + count(landings().size(), "stop") + "…",
                forDestination
                        ? land(s)
                                ? "No other Wagon Depot nearby. Wagons only drive between depots."
                                : "No other Delivery Landing nearby. Skiffs only sail between landings."
                        : "No landings or depots near this hub.",
                forDestination ? destination : source,
                forDestination ? this::destinationEntries : this::sourceEntries,
                pos -> {
                    dropdown = null;
                    if (forDestination) {
                        destination = pos;
                        selectionNotice = "";
                        updated();
                    } else {
                        selectSource(pos);
                        TransportCameraController.focus(pos);
                    }
                });
    }

    /** Shows the selected stop's next route; the server answers with that route's details. */
    private void nextRoute() {
        var s = selectedSource();
        if (cooldown > 0 || s == null || s.routeSlots() < 2) return;
        selectionNotice = "";
        closeChoices();
        TransportCameraController.sendRoute(s, (s.routeIndex() + 1) % s.routeSlots());
        cooldown = 10;
        updated();
    }

    /** The saved path of one of a stop's routes, whichever the panel shows. */
    private static List<BlockPos> walkPath(TransportHubPayload.LandingView s, int route) {
        if (route == s.routeIndex()) return s.route();
        for (var other : s.otherRoutes()) if (other.index() == route) return other.path();
        return List.of();
    }

    /** The route a Link click would save into: the one already going to B, a free one, or the one shown. */
    private static int linkRoute(TransportHubPayload.LandingView s, TransportHubPayload.LandingView d) {
        int existing = s.routeTo(d.pos());
        if (existing >= 0) return existing;
        int free = s.freeRoute();
        return s.hasDestination() && free >= 0 ? free : s.routeIndex();
    }

    private void send(int action) {
        if (cooldown > 0) return;
        selectionNotice = "";
        closeChoices();
        TransportCameraController.send(action, selectedSource(), selectedDestination(), selectedBoat(), -1);
        cooldown = 10;
        updated();
    }

    @Override
    public void tick() {
        if (cooldown > 0 && --cooldown == 0) updated();
        if (cargoEditor != null) cargoEditor.tick();
        if (serverNoticeTicks > 0) serverNoticeTicks--;
        cameraInput.tick(choices.isEmpty() && dropdown == null && client != null && client.isWindowFocused());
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
                if (statusColor(landing) == SurveyBeaverSites.UNSUITABLE_COLOR) attention++;
            }
        String status = data.routePlanning()
                ? "Finding routes " + data.routesChecked() + "/" + data.routesTotal() + " · "
                        + count(data.candidates().size(), "route") + " ready"
                : count(data.landings().size(), "stop") + " · "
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
                context.fill(x + 5, y - 5, x + 8, y - 2, statusColor(landing));
            if (Math.hypot(mouseX - x, mouseY - y) < 12) hoveredMarker = marker;
        }
        if (count > 0) {
            context.fill(12, noticeY - 3, sideX - 9, noticeY + 1 + count * 10, 0xB8142D27);
            for (int i = 0; i < count; i++)
                context.drawText(textRenderer, lines.get(i), 16, noticeY + i * 10, 0xFFE3D096, false);
        }
        context.disableScissor();
        cargoLinesTop = cargoLinesBottom = checklistTop = checklistBottom = -1;
        int rosterHover = -1;
        if (s != null) {
            if (fleet) {
                rosterHover = renderRoster(context, s, mouseX, mouseY);
                renderStatus(context, s, fleetTextTop, height - 10);
            } else if (cargo)
                cargoEditor.render(context, s, s.hasDestination() ? landing(s.destination()) : null, mouseX, mouseY);
            else renderRoutesPanel(context, s, 138, height - 10);
        }
        context.fill(8, height - 41, sideX - 5, height - 8, 0xCF142D27);
        context.drawText(
                textRenderer, trim(SurveyCameraInput.HELP_PAN, sideX - 22), 12, height - 37, 0xFFF2EDD9, false);
        context.drawText(
                textRenderer, trim(SurveyCameraInput.HELP_ZOOM, sideX - 22), 12, height - 26, 0xFFB2D3C9, false);
        context.drawText(
                textRenderer, trim(SurveyCameraInput.HELP_ORBIT, sideX - 22), 12, height - 15, 0xFFB2D3C9, false);
        // Widgets under an open picker neither highlight nor show their tooltips through it.
        boolean overDropdown = dropdown != null && dropdown.contains(mouseX, mouseY);
        super.render(context, overDropdown ? -1 : mouseX, overDropdown ? -1 : mouseY, delta);
        if (dropdown != null) {
            dropdown.render(context, mouseX, mouseY, delta);
            String tip = dropdown.tooltip(mouseX, mouseY);
            if (tip != null) context.drawTooltip(textRenderer, Text.literal(tip), mouseX, mouseY);
            return;
        }
        if (!choices.isEmpty()) {
            renderChoices(context, mouseX, mouseY);
            return;
        }
        if (cargo
                && s != null
                && cargoEditor.renderOverlay(
                        context,
                        s,
                        client == null || client.player == null ? null : client.player.getInventory(),
                        mouseX,
                        mouseY)) return;
        if (count > 0
                && mouseX >= 12
                && mouseX < sideX - 8
                && mouseY >= noticeY - 3
                && mouseY <= noticeY + 1 + count * 10)
            context.drawTooltip(textRenderer, Text.literal(notice), mouseX, mouseY);
        else if (s != null && mouseX > sideX && mouseY >= cargoLinesTop && mouseY < cargoLinesBottom)
            context.drawTooltip(textRenderer, Text.literal(cargoHelp(s)), mouseX, mouseY);
        else if (s != null && mouseX > sideX && mouseY >= checklistTop && mouseY < checklistBottom)
            context.drawTooltip(textRenderer, Text.literal(checklistHelp(s)), mouseX, mouseY);
        else if (s != null && rosterHover >= 0) {
            var hovered = candidates().get(rosterHover);
            context.drawTooltip(
                    textRenderer,
                    Text.literal(hovered.name() + "\n" + fleetMessage(hovered) + "\nSpeed " + roman(hovered.speedTier())
                            + " · Capacity " + roman(hovered.capacityTier())
                            + (home(hovered) ? "" : "\nSelect it, then Assign.")),
                    mouseX,
                    mouseY);
        } else if (hoveredMarker != null && inMap(mouseX, mouseY))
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
                                                + route.steps()
                                                + (TransportWorldOverlay.road(hoveredRoute)
                                                        ? " road steps"
                                                        : " water blocks")
                                                + " · click to choose direction"),
                        mouseX,
                        mouseY);
        }
        if (mouseX >= 12 && mouseX < width - 78 && mouseY >= 24 && mouseY <= 38)
            context.drawTooltip(
                    textRenderer,
                    Text.literal(data.routesChecked() + " / " + data.routesTotal() + " pairs checked\n"
                            + data.candidates().size() + " feasible routes · "
                            + data.boats().size() + " nearby hulls"
                            + (s == null
                                    ? ""
                                    : "\n" + name(s) + " · " + s.assigned() + "/" + s.berths() + " " + hull(s) + "s · "
                                            + s.range()
                                            + (s.walk()
                                                    ? " footpath steps\n"
                                                    : land(s) ? " road steps\n" : " water steps\n")
                                            + cargoSummary(s) + "\n" + statusText(s))),
                    mouseX,
                    mouseY);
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
        if (source != null && destination != null) {
            var hut = new Key(source.asLong(), destination.asLong());
            if (TransportWorldOverlay.footpath(hut)) return hut;
        }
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
        if (options.isEmpty()) {
            // A hut's footpath has no direction to choose: clicking it selects the hut that walks it.
            for (var hit : TransportWorldOverlay.hits(x, y))
                if (TransportWorldOverlay.footpath(hit.key())) {
                    selectSource(BlockPos.fromLong(hit.key().first()));
                    return;
                }
            return;
        }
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
                            + (r == null
                                    ? ""
                                    : "\n" + r.steps()
                                            + (TransportWorldOverlay.road(c.key())
                                                    ? " road steps over open ground"
                                                    : " connected water blocks"))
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
        rosterOffset = 0;
        fleet = false;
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

    private boolean home(TransportHubPayload.BoatView b) {
        return b.assigned() && b.owner().equals(source);
    }

    /** Assigned boats not in the snapshot: stowed while they cross unloaded river. */
    private int away(@Nullable TransportHubPayload.LandingView s) {
        return s == null
                ? 0
                : Math.max(
                        0,
                        s.assigned()
                                - (int) candidates().stream().filter(this::home).count());
    }

    private String statusText(int status, boolean land) {
        return Text.translatable(dev.riversandroots.client.DeliveryText.status(status, land))
                .getString();
    }

    /** A stop's status in words: a hut's own, or a landing's or depot's translated one. */
    private String statusText(TransportHubPayload.LandingView l) {
        return l.walk() ? CarrierHutBlockEntity.Status.of(l.status()).label() : statusText(l.status(), l.land());
    }

    /** The severity colour of any stop: a hut's tone, or a landing's status colour. */
    private int statusColor(TransportHubPayload.LandingView l) {
        if (!l.walk()) return statusColor(l.status());
        return switch (CarrierHutBlockEntity.Status.of(l.status()).tone()) {
            case GOOD -> SurveyBeaverSites.SUITABLE_COLOR;
            case PROBLEM -> SurveyBeaverSites.UNSUITABLE_COLOR;
            case QUIET -> SurveyHighlightPalette.alpha(SurveyHighlightPalette.BLUE, 255);
            case ATTENTION -> SurveyBeaverSites.NEEDS_RESTORATION_COLOR;
        };
    }

    private static boolean land(@Nullable TransportHubPayload.LandingView l) {
        return l != null && l.land();
    }

    /** The hull and stop words for the selected source: skiff and landing, or wagon and depot. */
    private static String hull(@Nullable TransportHubPayload.LandingView l) {
        return l != null && l.walk() ? "Cogling" : land(l) ? "wagon" : "skiff";
    }

    private static String stop(@Nullable TransportHubPayload.LandingView l) {
        return l != null && l.walk() ? "hut" : land(l) ? "depot" : "landing";
    }

    /** The Fleet roster grows with its boats, and the fleet buttons sit directly beneath it. */
    private void layoutPanel() {
        link.setY(114);
        focus.setY(114);
        if (!fleet) return;
        int rows = candidates().size(), extra = away(selectedSource()) > 0 ? 11 : 0;
        // Leave room for three button rows and at least the status line with one line of its hint.
        int room = height - 10 - ROSTER_TOP - extra - 70 - 22;
        rosterRows = Math.clamp(room / ROW, 1, Math.max(1, rows));
        rosterOffset = Math.clamp(rosterOffset, 0, Math.max(0, rows - rosterRows));
        int y = ROSTER_TOP + Math.max(1, Math.min(rows, rosterRows)) * ROW + extra + 4;
        assign.setY(y);
        focus.setY(y);
        pause.setY(y + 22);
        back.setY(y + 22);
        clear.setY(y + 44);
        fleetTextTop = y + 70;
    }

    private int rosterAt(double mouseX, double mouseY) {
        int x = sideX + 8, w = sideWidth - 16;
        if (!fleet || mouseX < x || mouseX >= x + w || mouseY < ROSTER_TOP || mouseY >= ROSTER_TOP + rosterRows * ROW)
            return -1;
        if ((mouseY - ROSTER_TOP) % ROW >= ROW - 2) return -1;
        int index = rosterOffset + (int) (mouseY - ROSTER_TOP) / ROW;
        return index < candidates().size() ? index : -1;
    }

    private int rosterColor(TransportHubPayload.BoatView b) {
        if (home(b) && !b.crew()) return SurveyBeaverSites.UNSUITABLE_COLOR;
        if (home(b)) return SurveyBeaverSites.SUITABLE_COLOR;
        var a = assignment(b);
        return a != null && a.eligible()
                ? SurveyHighlightPalette.alpha(SurveyHighlightPalette.BLUE, 255)
                : SurveyBeaverSites.NEEDS_RESTORATION_COLOR;
    }

    private String whereIs(TransportHubPayload.BoatView b, TransportHubPayload.LandingView s) {
        if (near(b, s.pos())) return "at A";
        var to = s.hasDestination() ? landing(s.destination()) : null;
        return to != null && near(b, to.pos()) ? "at B" : s.land() ? "on the road" : "on the river";
    }

    private static boolean near(TransportHubPayload.BoatView b, BlockPos p) {
        double dx = b.pos().x - p.getX() - .5, dz = b.pos().z - p.getZ() - .5;
        return dx * dx + dz * dz <= 64;
    }

    /** A selectable list of this landing's fleet and the hulls nearby; returns the hovered row or -1. */
    private int renderRoster(DrawContext context, TransportHubPayload.LandingView s, int mouseX, int mouseY) {
        int x = sideX + 8, w = sideWidth - 16;
        if (s.walk()) {
            context.drawText(
                    textRenderer,
                    trim("Coglings · " + s.assigned() + " of " + s.berths() + " hired", w - 4),
                    x + 2,
                    93,
                    MUTED,
                    false);
            var lines = textRenderer.wrapLines(
                    Text.literal(
                            s.assigned() == 0
                                    ? "No Coglings yet. Right-click " + s.name()
                                            + " with a Cogling to hire one; up to three carry for each hut."
                                    : "They walk the footpath, carry up to 16 of one item each way and wait at the"
                                            + " door between trips. Hire or dismiss them at the hut."),
                    w - 4);
            for (int i = 0; i < Math.min(3, lines.size()); i++)
                context.drawText(textRenderer, lines.get(i), x + 2, ROSTER_TOP + 2 + i * 10, NOTE, false);
            return -1;
        }
        var rows = candidates();
        context.drawText(
                textRenderer,
                trim(
                        (s.land() ? "Wagons · " : "Skiffs · ") + s.assigned() + " of " + s.berths() + " berths in use",
                        w - 4),
                x + 2,
                93,
                MUTED,
                false);
        if (rows.isEmpty()) {
            var lines = textRenderer.wrapLines(
                    Text.literal(
                            s.land()
                                    ? "No wagon at " + s.name()
                                            + "'s bays. Set a Cargo Wagon down in front of it and seat a Cogling; it joins by itself."
                                    : "No skiff at " + s.name()
                                            + "'s berths. Launch a Transport Skiff in front of it and seat a Cogling; it joins by itself."),
                    w - 4);
            for (int i = 0; i < Math.min(2, lines.size()); i++)
                context.drawText(textRenderer, lines.get(i), x + 2, ROSTER_TOP + 2 + i * 10, NOTE, false);
        }
        int hover = rosterAt(mouseX, mouseY);
        for (int row = 0; row < rosterRows && rosterOffset + row < rows.size(); row++) {
            int index = rosterOffset + row, y = ROSTER_TOP + row * ROW;
            var b = rows.get(index);
            boolean selected = b.id().equals(boat), fleetBoat = home(b);
            context.fill(x, y, x + w, y + ROW - 2, selected ? 0xFF294C3D : hover == index ? 0xFF294239 : 0xFF1D392F);
            context.fill(x, y, x + 3, y + ROW - 2, rosterColor(b));
            String tag = fleetBoat ? "Fleet" : "Nearby";
            int tagWidth = textRenderer.getWidth(tag);
            context.drawText(
                    textRenderer, trim(b.name(), w - tagWidth - 14), x + 6, y + 2, selected ? NOTE : INK, false);
            context.drawText(
                    textRenderer,
                    tag,
                    x + w - tagWidth - 3,
                    y + 2,
                    fleetBoat ? SurveyBeaverSites.SUITABLE_COLOR : DIM,
                    false);
            var a = assignment(b);
            String detail = (b.crew() ? "Crewed" : "No crew") + " · "
                    + (fleetBoat
                            ? b.cargo() + " items · " + whereIs(b, s)
                            : a != null && a.eligible() ? "can join" : "can't join yet");
            context.drawText(textRenderer, trim(detail, w - 10), x + 6, y + 12, MUTED, false);
        }
        int listed = Math.max(1, Math.min(rows.size(), rosterRows));
        if (rows.size() > rosterRows) {
            // A thin scrollbar in the panel margin; the wheel scrolls the list.
            int track = listed * ROW - 2, thumb = Math.max(6, track * rosterRows / rows.size());
            int offset = (track - thumb) * rosterOffset / Math.max(1, rows.size() - rosterRows);
            context.fill(x + w + 2, ROSTER_TOP, x + w + 4, ROSTER_TOP + track, 0xFF355145);
            context.fill(x + w + 2, ROSTER_TOP + offset, x + w + 4, ROSTER_TOP + offset + thumb, 0xFF9DBB9A);
        }
        int away = away(s);
        if (away > 0)
            context.drawText(
                    textRenderer,
                    trim("+" + away + (s.land() ? " more on unloaded roads" : " more crossing unloaded river"), w - 4),
                    x + 2,
                    ROSTER_TOP + listed * ROW + 1,
                    DIM,
                    false);
        return hover;
    }

    /** Every setup requirement for A at once, instead of only the first one that blocks it. */
    private List<Check> checklist(TransportHubPayload.LandingView s) {
        var to = s.hasDestination() ? landing(s.destination()) : selectedDestination();
        String a = s.name(), b = to == null ? "B" : to.name();
        if (s.walk()) return hutChecklist(s, to, a, b);
        int status = s.status();
        boolean uncrewed = candidates().stream().anyMatch(boat -> home(boat) && !boat.crew());
        boolean blocked = status == 4 || status == 5 || status == 14;
        boolean noCargo = status == 15 || status == 21 || status == 24;
        boolean moving = status == 7 || status == 8 || status == 9 || status == 10 || status == 23;
        return List.of(
                new Check(
                        "Route",
                        s.hasDestination() ? DONE : NEEDED,
                        s.hasDestination() ? "Linked to " + b + "." : "Choose B, then Link route."),
                new Check(
                        "A worker",
                        s.worker() ? DONE : NEEDED,
                        s.worker() ? a + " has a dockhand." : "Right-click " + a + " with a Cogling."),
                to == null
                        ? new Check("B worker", UNKNOWN, "Choose a destination first.")
                        : new Check(
                                "B worker",
                                to.worker() ? DONE : NEEDED,
                                to.worker() ? b + " has a dockhand." : "Right-click " + b + " with a Cogling."),
                new Check(
                        s.land() ? "Wagon" : "Skiff",
                        s.assigned() == 0 || uncrewed ? NEEDED : DONE,
                        s.assigned() == 0
                                ? s.land()
                                        ? "Set a Cargo Wagon down in front of " + a
                                                + " and seat a Cogling. It joins the route by itself."
                                        : "Launch a Transport Skiff in front of " + a
                                                + " and seat a Cogling. It joins the route by itself."
                                : uncrewed
                                        ? "A " + hull(s) + " in this fleet has no Cogling aboard."
                                        : count(s.assigned(), hull(s)) + " in the fleet."),
                new Check(
                        s.land() ? "Road" : "Water",
                        blocked ? NEEDED : s.hasDestination() ? DONE : UNKNOWN,
                        blocked
                                ? statusText(status, s.land()) + "."
                                : s.hasDestination()
                                        ? s.land() ? "Open ground joins A and B." : "Open water joins A and B."
                                        : "Checked when the route is linked."),
                new Check(
                        "Cargo",
                        noCargo ? NEEDED : moving ? DONE : UNKNOWN,
                        noCargo
                                ? statusText(status, s.land()) + ". Stock " + a + " or change its samples."
                                : moving ? "Cargo is moving." : "Checked when a " + hull(s) + " is ready to load."));
    }

    /** A hut's setup: its storage, its Coglings, the other hut's storage, the footpath and something to carry. */
    private List<Check> hutChecklist(
            TransportHubPayload.LandingView s, @Nullable TransportHubPayload.LandingView to, String a, String b) {
        var status = CarrierHutBlockEntity.Status.of(s.status());
        boolean unattached = status == CarrierHutBlockEntity.Status.NO_STORAGE
                || status == CarrierHutBlockEntity.Status.DOOR_BLOCKED;
        boolean pathProblem =
                status == CarrierHutBlockEntity.Status.NO_PATH || status == CarrierHutBlockEntity.Status.BLOCKED;
        boolean far = status == CarrierHutBlockEntity.Status.TARGET_MISSING
                || status == CarrierHutBlockEntity.Status.TARGET_UNATTACHED;
        return List.of(
                new Check(
                        "Link",
                        s.hasDestination() ? DONE : NEEDED,
                        s.hasDestination() ? "Carries to " + b + "." : "Choose B, then Link route."),
                new Check(
                        "A storage",
                        unattached ? NEEDED : DONE,
                        unattached ? status.label() + ". " + status.hint() : a + " is attached to its storage."),
                new Check(
                        "Coglings",
                        s.assigned() == 0 ? NEEDED : DONE,
                        s.assigned() == 0
                                ? "Right-click " + a + " with a Cogling."
                                : count(s.assigned(), "Cogling") + " hired."),
                new Check(
                        "B storage",
                        far ? NEEDED : s.hasDestination() ? DONE : UNKNOWN,
                        far
                                ? status.label() + ". " + status.hint()
                                : s.hasDestination() ? b + " is ready." : "Choose B first."),
                new Check(
                        "Footpath",
                        pathProblem ? NEEDED : s.hasDestination() ? DONE : UNKNOWN,
                        pathProblem
                                ? status.label() + ". " + status.hint()
                                : s.hasDestination()
                                        ? Math.max(0, s.route().size() - 1) + " steps between the doors."
                                        : "Planned when you link."),
                new Check(
                        "Cargo",
                        status == CarrierHutBlockEntity.Status.WAITING
                                ? NEEDED
                                : status == CarrierHutBlockEntity.Status.CARRYING ? DONE : UNKNOWN,
                        status == CarrierHutBlockEntity.Status.WAITING
                                ? "Nothing to carry. Stock " + a + "'s storage or change its samples."
                                : status == CarrierHutBlockEntity.Status.CARRYING
                                        ? "Coglings are carrying."
                                        : "Checked once the hut is linked and staffed."));
    }

    private String checklistHelp(TransportHubPayload.LandingView s) {
        StringBuilder text = new StringBuilder("Setup for " + s.name() + " (A)");
        for (var check : checklist(s))
            text.append("\n")
                    .append(check.state() == DONE ? "Done" : check.state() == NEEDED ? "Needed" : "Later")
                    .append(" · ")
                    .append(check.label())
                    .append(": ")
                    .append(check.detail());
        return text.toString();
    }

    private String cargoHelp(TransportHubPayload.LandingView s) {
        return cargoSummary(s) + "\n\nClick to edit in the Cargo tab. These are " + s.name()
                + "'s own settings: its menu shows the same samples, and a change in either place appears in both."
                + " Changes apply to the next round trip.";
    }

    /** Who carries this stop's cargo, for cargo wording. */
    private static String carrier(@Nullable TransportHubPayload.LandingView l) {
        return l != null && l.walk() ? "Coglings" : land(l) ? "wagons" : "skiffs";
    }

    private void marker(DrawContext context, int x, int y, int state) {
        if (state == UNKNOWN) context.drawBorder(x, y, 6, 6, DIM);
        else
            context.fill(
                    x,
                    y,
                    x + 6,
                    y + 6,
                    state == DONE ? SurveyBeaverSites.SUITABLE_COLOR : SurveyBeaverSites.UNSUITABLE_COLOR);
    }

    /**
     * Routes tab: the setup checklist while anything is missing, the route's status and next step, then its
     * saved cargo. A short panel drops the cargo summary first, then the checklist, never the status.
     */
    private void renderRoutesPanel(DrawContext context, TransportHubPayload.LandingView s, int top, int bottom) {
        int x = sideX + 10, textWidth = sideWidth - 22;
        var checks = checklist(s);
        boolean incomplete = checks.stream().anyMatch(c -> c.state() == NEEDED);
        int checklistHeight = 11 + (checks.size() + 1) / 2 * 11 + 4, cargoHeight = 7 + 11 + 20;
        boolean showChecklist = incomplete && bottom - top >= 11 + checklistHeight;
        boolean showCargo = bottom - top >= 11 + cargoHeight + (showChecklist ? checklistHeight : 0);
        int y = top;
        if (showChecklist) {
            long done = checks.stream().filter(c -> c.state() == DONE).count();
            checklistTop = y;
            context.drawText(
                    textRenderer,
                    trim("Setup · " + done + " of " + checks.size() + " done", textWidth),
                    x,
                    y,
                    MUTED,
                    false);
            y += 11;
            int column = textWidth / 2;
            for (int i = 0; i < checks.size(); i++) {
                var check = checks.get(i);
                int cx = x + (i % 2) * column, cy = y + (i / 2) * 11;
                marker(context, cx, cy + 1, check.state());
                context.drawText(
                        textRenderer,
                        trim(check.label(), column - 10),
                        cx + 9,
                        cy,
                        check.state() == NEEDED ? INK : check.state() == DONE ? MUTED : DIM,
                        false);
            }
            y += (checks.size() + 1) / 2 * 11;
            checklistBottom = y;
            y += 4;
        }
        y = renderStatus(context, s, y, bottom - (showCargo ? cargoHeight : 0));
        if (!showCargo) return;
        context.fill(x, y + 2, x + textWidth, y + 3, 0x66619496);
        y += 7;
        cargoLinesTop = y;
        context.drawText(textRenderer, trim("Cargo · click to edit", textWidth), x, y, DIM, false);
        y += 11;
        context.drawText(textRenderer, trim("A → B: " + s.filter(), textWidth), x, y, INK, false);
        y += 10;
        context.drawText(
                textRenderer,
                trim("B → A: " + (s.returnCargoEnabled() ? s.returnFilter() : "off"), textWidth),
                x,
                y,
                s.returnCargoEnabled() ? INK : DIM,
                false);
        cargoLinesBottom = y + 10;
    }

    /** The landing's status in its severity colour, then as much of its next step as fits. */
    private int renderStatus(DrawContext context, TransportHubPayload.LandingView s, int y, int bottom) {
        int x = sideX + 10, textWidth = sideWidth - 22;
        if (y + 9 > bottom) return y;
        // Status 0 tells the player to use a hub; here, say what to do in it.
        boolean linked = s.hasDestination();
        String status = linked ? statusText(s) : "Not linked yet";
        String hint =
                linked ? statusHint(s) : "Choose B with the button above or by clicking a route line, then Link route.";
        int color = linked ? statusColor(s) : SurveyBeaverSites.NEEDS_RESTORATION_COLOR;
        context.fill(x, y, x + 3, y + 8, color);
        context.drawText(textRenderer, trim(status, textWidth - 6), x + 6, y, color, false);
        y += 11;
        for (var line : textRenderer.wrapLines(Text.literal(hint), textWidth)) {
            if (y + 9 > bottom) break;
            context.drawText(textRenderer, line, x, y, MUTED, false);
            y += 10;
        }
        return y;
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
        if (dropdown != null) {
            if (dropdown.mouseClicked(x, y, button)) return true;
            // A click elsewhere closes the picker; on the other picker's button it opens that one instead.
            var other = dropdownForDestination ? sourceButton : destinationButton;
            dropdown = null;
            if (other.visible && other.isMouseOver(x, y)) other.mouseClicked(x, y, button);
            return true;
        }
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
        var s = selectedSource();
        if (cargo
                && s != null
                && cargoEditor.mouseClicked(
                        x, y, button, s, client == null || client.player == null ? null : client.player.getInventory()))
            return true;
        // Clicking the Routes tab's cargo summary opens the Cargo tab to edit it.
        if (!fleet && !cargo && s != null && x > sideX && y >= cargoLinesTop && y < cargoLinesBottom) {
            showTab(false, true);
            return true;
        }
        if (super.mouseClicked(x, y, button)) return true;
        int row = rosterAt(x, y);
        if (row >= 0 && button == 0) {
            boat = candidates().get(row).id();
            updated();
            return true;
        }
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
                    var target = landing(marker.pos());
                    if (target != null && !pairable(selectedSource(), target))
                        selectionNotice = land(selectedSource())
                                ? "Wagons only drive between Wagon Depots. Shift-click another depot, or click that landing to make it A."
                                : "Skiffs only sail between Delivery Landings. Shift-click another landing, or click that depot to make it A.";
                    else {
                        destination = marker.pos();
                        selectionNotice = "";
                    }
                    updated();
                } else selectSource(marker.pos());
            } else openChoices(x, y);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (dropdown != null && dropdown.contains(x, y)) {
            dropdown.scroll(vertical);
            return true;
        }
        if (!choices.isEmpty()) {
            if (vertical != 0) scrollChoices(vertical > 0 ? -1 : 1);
            return true;
        }
        if (fleet && x > sideX && y >= ROSTER_TOP && y < ROSTER_TOP + rosterRows * ROW && vertical != 0) {
            rosterOffset -= (int) Math.signum(vertical);
            updated();
            return true;
        }
        if (inMap(x, y) && cameraInput.zoom(vertical)) return true;
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (dropdown != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                dropdown = null;
                return true;
            }
            // Typing searches; it never pans the camera or triggers the hub's shortcuts.
            return dropdown.keyPressed(key, scan, modifiers);
        }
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
        if (key == GLFW.GLFW_KEY_ESCAPE && cargoEditor.pickerOpen()) {
            cargoEditor.close();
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
    public boolean charTyped(char chr, int modifiers) {
        if (dropdown != null) return dropdown.charTyped(chr, modifiers);
        return super.charTyped(chr, modifiers);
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
        dropdown = null;
        TransportCameraController.removed(client, this);
        super.removed();
    }
}
