package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.RiverDeliveryContent;
import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.restoration.SurveyCameraRig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Transport session using the exact same bounded SurveyCameraRig as the river table. */
public final class TransportCameraController {
    private static Session active;

    private static final class Session {
        final ClientWorld world;
        final TransportHubScreen screen;
        final SurveyCameraView view;
        final SurveyCameraRig rig;
        TransportHubPayload data;
        long packetAt, pingAt;
        boolean sawWater;

        Session(MinecraftClient client, TransportHubScreen screen, TransportHubPayload data) {
            this.screen = screen;
            this.data = data;
            view = new SurveyCameraView(client, screen, bounds(data), data.hub(), () -> this.data.water());
            world = view.world();
            rig = view.rig();
            packetAt = pingAt = world.getTime();
            sawWater = !data.water().isEmpty();
        }
    }

    private TransportCameraController() {}

    public static boolean isActive() {
        return active != null;
    }

    @Nullable
    public static SurveyCameraView view() {
        return active == null ? null : active.view;
    }

    public static String viewNotice() {
        return active == null ? "" : active.view.notice;
    }

    @Nullable
    public static TransportHubPayload data() {
        return active == null ? null : active.data;
    }

    @Nullable
    public static SurveyCameraRig rig() {
        return active == null ? null : active.rig;
    }

    public static float projectionOffsetX() {
        return active == null ? 0 : (float) active.screen.viewport().projectionX();
    }

    public static float projectionOffsetY() {
        return active == null ? 0 : (float) active.screen.viewport().projectionY();
    }

    public static void accept(TransportHubPayload payload, MinecraftClient client) {
        if (active != null && active.data.session().equals(payload.session())) {
            if (!active.data.hub().equals(payload.hub())
                    || !active.data.generation().equals(payload.generation())
                    || payload.revision() < active.data.revision()) return;
            if (payload.closed()) {
                end(client, payload.notice(), false);
                return;
            }
            active.data = payload;
            active.packetAt = active.world.getTime();
            boolean first = !active.sawWater && !payload.water().isEmpty();
            active.sawWater |= !payload.water().isEmpty();
            active.view.bounds(bounds(payload), first);
            active.screen.updated();
            return;
        }
        if (!payload.open()
                || payload.closed()
                || client.player == null
                || client.world == null
                || !client.player.isAlive()) return;
        client.setScreen(new TransportHubScreen(payload));
    }

    static void begin(MinecraftClient client, TransportHubScreen screen, TransportHubPayload payload) {
        if (client.world == null || client.player == null) return;
        if (active != null && active.screen == screen) return;
        finish(client, true);
        active = new Session(client, screen, payload);
        active.view.activate(client);
    }

    public static void tick(MinecraftClient client) {
        if (active == null) return;
        Session session = active;
        switch (session.view.tick(client, RiverDeliveryContent.HUB, session.packetAt)) {
            case READY -> {
                if (session.world.getTime() < session.pingAt || session.world.getTime() - session.pingAt >= 100) {
                    send(TransportActionPayload.PING, null, null, null, -1);
                    session.pingAt = session.world.getTime();
                }
            }
            case CONTEXT_CHANGED -> finish(client, false);
            case HURT, MOVED -> end(client, "Transport planning closed: return to your character.", true);
            case ANCHOR_MISSING -> end(client, "The Transport Hub is no longer available.", true);
            case EXPIRED -> end(client, "Transport connection expired. Open the hub again.", true);
            case CAMERA_CHANGED -> end(client, "", true);
        }
    }

    public static void send(
            int action,
            @Nullable TransportHubPayload.LandingView source,
            @Nullable TransportHubPayload.LandingView destination,
            @Nullable TransportHubPayload.BoatView boat,
            int slot) {
        if (active == null || !ClientPlayNetworking.canSend(TransportActionPayload.ID)) return;
        ClientPlayNetworking.send(new TransportActionPayload(
                active.data.session(),
                active.data.hub(),
                action,
                source == null ? BlockPos.ORIGIN : source.pos(),
                source == null ? TransportActionPayload.NONE : source.generation(),
                destination == null ? BlockPos.ORIGIN : destination.pos(),
                destination == null ? TransportActionPayload.NONE : destination.generation(),
                boat == null ? TransportActionPayload.NONE : boat.id(),
                slot));
    }

    /** Shows another of the source's routes; later commands for that stop edit the route shown. */
    public static void sendRoute(TransportHubPayload.LandingView source, int route) {
        if (active == null || !ClientPlayNetworking.canSend(TransportActionPayload.ID)) return;
        ClientPlayNetworking.send(new TransportActionPayload(
                active.data.session(),
                active.data.hub(),
                TransportActionPayload.ROUTE,
                source.pos(),
                source.generation(),
                BlockPos.ORIGIN,
                TransportActionPayload.NONE,
                TransportActionPayload.NONE,
                0,
                route));
    }

    /** Edits one sample of the source's own cargo filter; -1 clears the slot. */
    public static void sendSample(TransportHubPayload.LandingView source, int sampleSlot, int inventorySlot) {
        if (active == null || !ClientPlayNetworking.canSend(TransportActionPayload.ID)) return;
        ClientPlayNetworking.send(new TransportActionPayload(
                active.data.session(),
                active.data.hub(),
                TransportActionPayload.SAMPLE,
                source.pos(),
                source.generation(),
                BlockPos.ORIGIN,
                TransportActionPayload.NONE,
                TransportActionPayload.NONE,
                inventorySlot,
                sampleSlot));
    }

    public static void pan(double forward, double right) {
        if (active != null) active.view.pan(forward, right);
    }

    public static void grab(double x, double y, double height) {
        if (active != null) active.view.grab(x, y, height);
    }

    public static void focus(BlockPos pos) {
        if (active != null) active.view.focus(pos, 32);
    }

    public static void home() {
        if (active != null) active.view.home();
    }

    static void removed(MinecraftClient client, TransportHubScreen screen) {
        if (active != null && active.screen == screen) finish(client, true);
    }

    public static void disconnected(MinecraftClient client) {
        finish(client, false);
    }

    private static void end(MinecraftClient client, String reason, boolean tellServer) {
        var screen = active == null ? null : active.screen;
        finish(client, tellServer);
        if (client.currentScreen == screen && client.player != null) client.setScreen(null);
        if (!reason.isBlank() && client.player != null) client.player.sendMessage(Text.literal(reason), true);
    }

    private static void finish(MinecraftClient client, boolean tellServer) {
        if (active == null) return;
        Session old = active;
        if (tellServer && client.world == old.world && client.getNetworkHandler() != null)
            send(TransportActionPayload.CLOSE, null, null, null, -1);
        active = null;
        TransportWorldOverlay.clear();
        old.view.finish(client);
    }

    private static SurveyCameraRig.Bounds bounds(TransportHubPayload data) {
        double minX = data.hub().getX() - 8,
                maxX = data.hub().getX() + 8,
                minZ = data.hub().getZ() - 8,
                maxZ = data.hub().getZ() + 8,
                y = data.hub().getY();
        for (BlockPos p : data.water()) {
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX() + 1);
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ() + 1);
            y = Math.max(y, p.getY() + 1);
        }
        for (var l : data.landings()) {
            minX = Math.min(minX, l.pos().getX() - 4);
            maxX = Math.max(maxX, l.pos().getX() + 5);
            minZ = Math.min(minZ, l.pos().getZ() - 4);
            maxZ = Math.max(maxZ, l.pos().getZ() + 5);
            y = Math.max(y, l.pos().getY() + 1);
        }
        return new SurveyCameraRig.Bounds(minX, maxX, minZ, maxZ, y);
    }
}
