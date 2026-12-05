package dev.riversandroots.client.survey;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.SurveyCameraRig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Owns a temporary client-only view entity. No player teleport or server game-mode change occurs. */
public final class SurveyCameraController {
    private static Session active;

    private SurveyCameraController() {}

    private static final class Session {
        final ClientWorld world;
        final RiverSurveyScreen screen;
        final SurveyCameraView view;
        final SurveyCameraRig rig;
        RestorationPayload data;
        long lastPacketAt;
        int selected;
        int targetIndex;
        boolean sawReady;

        Session(MinecraftClient client, RiverSurveyScreen screen, RestorationPayload data) {
            this.screen = screen;
            this.data = data;
            view = new SurveyCameraView(client, screen, bounds(data), data.table(), () -> this.data.water());
            world = view.world();
            rig = view.rig();
            sawReady = data.status() == RestorationPayload.READY;
            selected = firstOpenTask(data);
            lastPacketAt = world.getTime();
        }
    }

    public static boolean isActive() {
        return active != null;
    }

    @Nullable
    public static SurveyCameraView view() {
        return active == null ? null : active.view;
    }

    @Nullable
    public static RestorationPayload data() {
        return active == null ? null : active.data;
    }

    @Nullable
    public static SurveyCameraRig rig() {
        return active == null ? null : active.rig;
    }

    public static int selectedIndex() {
        return active == null ? -1 : active.selected;
    }

    public static int targetIndex() {
        return active == null ? 0 : active.targetIndex;
    }

    public static String viewNotice() {
        if (active == null) return "";
        if (!active.world.isChunkLoaded(
                (int) Math.floor(active.rig.focusX()) >> 4, (int) Math.floor(active.rig.focusZ()) >> 4))
            return "This river section is unloaded. Track a task and approach on foot.";
        return active.view.notice;
    }

    public static float projectionOffsetX() {
        return active == null ? 0 : (float) active.screen.viewport().projectionX();
    }

    public static float projectionOffsetY() {
        return active == null ? 0 : (float) active.screen.viewport().projectionY();
    }

    @Nullable
    public static RestorationPayload.TaskView selectedTask() {
        if (active == null || active.data.tasks().isEmpty()) return null;
        return active.data
                .tasks()
                .get(Math.clamp(active.selected, 0, active.data.tasks().size() - 1));
    }

    public static void accept(RestorationPayload payload, MinecraftClient client) {
        if (active != null && active.data.session().equals(payload.session())) {
            if (!active.data.table().equals(payload.table())) return;
            if (payload.status() == RestorationPayload.CLOSED) {
                endView(client, payload.message(), false);
                return;
            }
            if (payload.revision() < active.data.revision()) return;
            String selected = selectedTask() == null ? "" : selectedTask().key();
            if (payload.range() != active.data.range()) active.sawReady = false;
            active.data = payload;
            active.lastPacketAt = active.world.getTime();
            SurveyBeaverSites.surveyUpdated(payload);
            SurveyFishPatches.surveyUpdated(payload);
            boolean firstReady = !active.sawReady && payload.status() == RestorationPayload.READY;
            active.view.bounds(bounds(payload), firstReady);
            active.sawReady |= payload.status() == RestorationPayload.READY;
            active.selected = firstOpenTask(payload);
            for (int i = 0; i < payload.tasks().size(); i++)
                if (payload.tasks().get(i).key().equals(selected)) active.selected = i;
            if (selectedTask() != null && !selectedTask().targets().isEmpty())
                active.targetIndex %= selectedTask().targets().size();
            else active.targetIndex = 0;
            SurveyWorldHighlights.update(payload);
            active.screen.updated();
            return;
        }
        // Updates from a closed or previous table session must never reopen a view.
        if (!payload.open()
                || payload.status() == RestorationPayload.CLOSED
                || client.world == null
                || client.player == null
                || !client.player.isAlive()) return;
        if (active != null) finish(client, true);
        client.setScreen(new RiverSurveyScreen(payload));
    }

    static void begin(MinecraftClient client, RiverSurveyScreen screen, RestorationPayload payload) {
        if (client.world == null || client.player == null) return;
        if (active != null && active.screen == screen) return;
        active = new Session(client, screen, payload);
        SurveyBeaverSites.surveyUpdated(payload);
        SurveyFishPatches.surveyUpdated(payload);
        active.view.activate(client);
        SurveyWorldHighlights.update(payload);
    }

    public static void tick(MinecraftClient client) {
        if (active == null) return;
        Session session = active;
        switch (session.view.tick(client, RestorationContent.RIVER_SURVEY_TABLE, session.lastPacketAt)) {
            case READY -> {}
            case CONTEXT_CHANGED -> finish(client, false);
            case HURT -> endView(client, "Survey closed: return to your character.", true);
            case MOVED -> endView(client, "You moved away from the River Survey Table.", true);
            case ANCHOR_MISSING -> endView(client, "The River Survey Table is no longer available.", true);
            case EXPIRED -> endView(client, "Survey connection expired. Open the table again.", true);
            case CAMERA_CHANGED -> endView(client, "", true);
        }
    }

    public static void selectTask(int index) {
        if (active == null || index < 0 || index >= active.data.tasks().size()) return;
        active.selected = index;
        active.targetIndex = 0;
        focusTarget(false);
    }

    public static void pan(double forward, double right) {
        if (active != null) active.view.pan(forward, right);
    }

    public static void grab(double deltaX, double deltaY, double frameHeight) {
        if (active != null) active.view.grab(deltaX, deltaY, frameHeight);
    }

    public static void home() {
        if (active != null) active.view.home();
    }

    public static void focusTarget(boolean next) {
        var task = selectedTask();
        if (active == null || task == null || task.targets().isEmpty()) return;
        int start = next ? (active.targetIndex + 1) % task.targets().size() : active.targetIndex;
        int loaded = -1;
        for (int i = 0; i < task.targets().size(); i++) {
            int candidate = (start + i) % task.targets().size();
            BlockPos site = task.targets().get(candidate);
            if (active.world.isChunkLoaded(site.getX() >> 4, site.getZ() >> 4)) {
                loaded = candidate;
                break;
            }
        }
        if (loaded < 0) {
            active.view.notice = "These sites are unloaded. Track this task and approach on foot.";
            return;
        }
        active.targetIndex = loaded;
        active.view.notice = "";
        BlockPos pos = task.targets().get(active.targetIndex);
        active.view.focus(pos, 32);
    }

    public static void sendAction(int action) {
        if (action == RestorationActionPayload.REFRESH) {
            SurveyBeaverSites.invalidate();
            SurveyFishPatches.invalidate();
        }
        if (active != null && ClientPlayNetworking.canSend(RestorationActionPayload.ID))
            ClientPlayNetworking.send(new RestorationActionPayload(active.data.session(), active.data.table(), action));
    }

    public static void chooseRange(int range) {
        SurveyBeaverSites.invalidate();
        SurveyFishPatches.invalidate();
        if (active != null && ClientPlayNetworking.canSend(RestorationActionPayload.ID))
            ClientPlayNetworking.send(new RestorationActionPayload(
                    active.data.session(), active.data.table(), RestorationActionPayload.SET_RANGE, range, ""));
    }

    public static void chooseEcosystem(String ecosystem) {
        SurveyBeaverSites.invalidate();
        SurveyFishPatches.invalidate();
        if (active != null && ClientPlayNetworking.canSend(RestorationActionPayload.ID))
            ClientPlayNetworking.send(new RestorationActionPayload(
                    active.data.session(),
                    active.data.table(),
                    RestorationActionPayload.SET_ECOSYSTEM,
                    0,
                    "",
                    ecosystem));
    }

    public static void trackingUpdated() {
        if (active != null) active.screen.updated();
    }

    public static void beaverSitesUpdated() {
        if (active != null) active.screen.updated();
    }

    public static void focusBeaverSite(BlockPos site) {
        if (active == null) return;
        if (!active.world.isChunkLoaded(site.getX() >> 4, site.getZ() >> 4)) {
            active.view.notice =
                    "This bank is outside the loaded view. Use a closer table, or load its surroundings, then refresh.";
            return;
        }
        active.view.notice = "";
        active.view.focus(site, 32);
    }

    public static void focusFishPatch(BlockPos site) {
        if (active == null) return;
        if (!active.world.isChunkLoaded(site.getX() >> 4, site.getZ() >> 4)) {
            active.view.notice = "This fishing patch is outside the loaded view. Explore that river section to see it.";
            return;
        }
        active.view.notice = "";
        active.view.focus(site, 32);
    }

    public static void fishPatchesUpdated() {
        if (active != null) active.screen.updated();
    }

    static void removed(MinecraftClient client, RiverSurveyScreen screen) {
        if (active != null && active.screen == screen) finish(client, true);
    }

    public static void disconnected(MinecraftClient client) {
        finish(client, false);
    }

    private static void endView(MinecraftClient client, String reason, boolean tellServer) {
        RiverSurveyScreen screen = active == null ? null : active.screen;
        finish(client, tellServer);
        if (client.currentScreen == screen && client.world != null && client.player != null) client.setScreen(null);
        if (!reason.isBlank() && client.player != null) client.player.sendMessage(Text.literal(reason), true);
    }

    private static void finish(MinecraftClient client, boolean tellServer) {
        if (active == null) return;
        Session old = active;
        if (tellServer && client.world == old.world && client.getNetworkHandler() != null)
            sendAction(RestorationActionPayload.CLOSE);
        active = null;
        SurveyWorldHighlights.clear();
        old.view.finish(client);
    }

    private static int firstOpenTask(RestorationPayload data) {
        for (int i = 0; i < data.tasks().size(); i++)
            if (data.tasks().get(i).key().equals(data.trackedKey())) return i;
        for (int i = 0; i < data.tasks().size(); i++) if (!data.tasks().get(i).complete()) return i;
        return 0;
    }

    private static SurveyCameraRig.Bounds bounds(RestorationPayload data) {
        BlockPos seed = data.water().isEmpty() ? data.table() : data.seed();
        double minX = seed.getX(), maxX = minX + 1, minZ = seed.getZ(), maxZ = minZ + 1, y = seed.getY() + 1;
        for (BlockPos p : data.water()) {
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX() + 1);
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ() + 1);
            y = Math.max(y, p.getY() + 1);
        }
        return new SurveyCameraRig.Bounds(minX, maxX, minZ, maxZ, y);
    }
}
