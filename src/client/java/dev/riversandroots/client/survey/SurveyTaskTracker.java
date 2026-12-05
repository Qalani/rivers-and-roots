package dev.riversandroots.client.survey;

import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.network.RestorationTrackingPayload;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** A server-owned task follows the player after the temporary camera has closed. */
public final class SurveyTaskTracker {
    private static KeyBinding clearKey;
    private static Tracking tracking;
    // An already-in-flight heartbeat must not undo a player's explicit Untrack.
    private static UUID suppressedSession;
    private static BlockPos suppressedTable;

    private record Tracking(
            ClientWorld world,
            RestorationTrackingPayload data,
            @Nullable RestorationPayload.TaskView task,
            long receivedAt) {}

    private SurveyTaskTracker() {}

    public static void initialize() {
        clearKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.riversandroots.clear_tracking",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_J,
                "category.riversandroots"));
    }

    public static void accept(RestorationTrackingPayload payload, MinecraftClient client) {
        if (client.world == null
                || client.player == null
                || !client.world.getRegistryKey().getValue().equals(payload.dimension())) return;
        boolean matching = tracking != null
                && tracking.data.session().equals(payload.session())
                && tracking.data.table().equals(payload.table());
        if (payload.status() == RestorationTrackingPayload.CLEARED) {
            if (matching) {
                suppressedSession = payload.session();
                suppressedTable = payload.table();
                tracking = null;
                if (!payload.message().isBlank()) client.player.sendMessage(Text.literal(payload.message()), true);
            }
            SurveyCameraController.trackingUpdated();
            return;
        }
        if (payload.session().equals(suppressedSession) && payload.table().equals(suppressedTable)) return;
        if (matching && payload.revision() < tracking.data.revision()) return;
        var task = payload.task() != null ? payload.task() : matching ? tracking.task : null;
        tracking = new Tracking(client.world, payload, task, client.world.getTime());
        SurveyCameraController.trackingUpdated();
    }

    @Nullable
    public static RestorationPayload.TaskView task() {
        return tracking == null || MinecraftClient.getInstance().world != tracking.world ? null : tracking.task;
    }

    public static boolean isTracking(RestorationPayload view, RestorationPayload.TaskView task) {
        if (tracking != null
                && MinecraftClient.getInstance().world == tracking.world
                && tracking.data.table().equals(view.table())
                && tracking.task != null
                && tracking.task.key().equals(task.key())) return true;
        return !view.table().equals(suppressedTable) && task.key().equals(view.trackedKey());
    }

    public static void toggleSelected(MinecraftClient client) {
        var view = SurveyCameraController.data();
        var task = SurveyCameraController.selectedTask();
        if (view == null || task == null || !ClientPlayNetworking.canSend(RestorationActionPayload.ID)) return;
        if (isTracking(view, task)) {
            if (tracking != null) clear(client, true);
            else {
                suppressedSession = view.session();
                suppressedTable = view.table();
                ClientPlayNetworking.send(new RestorationActionPayload(
                        view.session(), view.table(), RestorationActionPayload.UNTRACK, view.range(), task.key()));
                SurveyCameraController.trackingUpdated();
            }
        } else {
            suppressedSession = null;
            suppressedTable = null;
            ClientPlayNetworking.send(new RestorationActionPayload(
                    view.session(), view.table(), RestorationActionPayload.TRACK, view.range(), task.key()));
        }
    }

    public static void tick(MinecraftClient client) {
        if (clearKey != null)
            while (clearKey.wasPressed()) {
                if (client.currentScreen == null && tracking != null) clear(client, true);
            }
        if (tracking == null) return;
        if (client.world != tracking.world || client.player == null) {
            disconnected();
            return;
        }
        if (!client.player.isAlive()) {
            clear(client, true);
            return;
        }
        BlockPos table = tracking.data.table();
        if (client.world.isChunkLoaded(table.getX() >> 4, table.getZ() >> 4)
                && !Registries.BLOCK
                        .getId(client.world.getBlockState(table).getBlock())
                        .toString()
                        .equals("riversandroots:river_survey_table")) clear(client, true);
    }

    public static void clear(MinecraftClient client, boolean tellServer) {
        Tracking old = tracking;
        if (old == null) return;
        suppressedSession = old.data.session();
        suppressedTable = old.data.table();
        tracking = null;
        if (tellServer && client.world == old.world && ClientPlayNetworking.canSend(RestorationActionPayload.ID)) {
            ClientPlayNetworking.send(new RestorationActionPayload(
                    old.data.session(),
                    old.data.table(),
                    RestorationActionPayload.UNTRACK,
                    old.data.range(),
                    old.task == null ? "" : old.task.key()));
            if (client.player != null) client.player.sendMessage(Text.literal("Restoration task cleared."), true);
        }
        SurveyCameraController.trackingUpdated();
    }

    public static void disconnected() {
        tracking = null;
        suppressedSession = null;
        suppressedTable = null;
    }

    public static int nearestTargetIndex(Vec3d position) {
        var task = task();
        if (task == null || task.targets().isEmpty()) return 0;
        int nearest = 0;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < task.targets().size(); i++) {
            double next = task.targets().get(i).toCenterPos().squaredDistanceTo(position);
            if (next < distance) {
                distance = next;
                nearest = i;
            }
        }
        return nearest;
    }

    public static boolean matchesClearKey(int key, int scanCode) {
        return clearKey != null && clearKey.matchesKey(key, scanCode);
    }

    public static void renderHud(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (tracking == null
                || client.world != tracking.world
                || client.player == null
                || client.options.hudHidden
                || client.currentScreen != null
                || SurveyCameraController.isActive()) return;
        var text = client.textRenderer;
        int width = Math.min(252, Math.max(144, context.getScaledWindowWidth() / 2 - 16));
        int x = context.getScaledWindowWidth() - width - 8, y = 8, inner = width - 24;
        var task = tracking.task;
        List<OrderedText> title =
                text.wrapLines(Text.literal(task == null ? "Checking selected improvement" : task.title()), inner);
        List<OrderedText> instructions =
                text.wrapLines(Text.literal(task == null ? tracking.data.message() : task.instructions()), inner);
        boolean stale = client.world.getTime() - tracking.receivedAt > 600;
        String status = stale
                ? "Waiting for survey updates..."
                : !tracking.data.message().isBlank()
                        ? tracking.data.message()
                        : tracking.data.status() == RestorationTrackingPayload.SCANNING
                                ? "Checking progress..."
                                : "Progress updates while you work";
        List<OrderedText> statusText = text.wrapLines(Text.literal(status), inner);
        int statusLines = Math.min(2, statusText.size());
        int titleLines = Math.min(3, title.size()),
                instructionLines = Math.min(width >= 200 ? 3 : 4, instructions.size());
        boolean hasTarget = task != null && !task.targets().isEmpty();
        List<OrderedText> reward = task == null || task.rewardText().isBlank()
                ? List.of()
                : text.wrapLines(Text.literal(task.rewardText()), inner);
        int rewardLines = Math.min(2, reward.size());
        int height = 82
                + titleLines * 11
                + instructionLines * 10
                + (hasTarget ? 23 : 0)
                + Math.max(0, statusLines - 1) * 10
                + (rewardLines == 0 ? 0 : rewardLines * 10 + 3);
        context.fill(x, y, x + width, y + height, SurveyStyle.PANEL);
        int accent = task != null && task.complete()
                ? SurveyStyle.HEALTHY
                : task == null
                        ? tracking == null ? SurveyStyle.GOLD : 0xFF000000 | tracking.data.outlineColour() & 0xFFFFFF
                        : 0xFF000000 | task.color() & 0xFFFFFF;
        context.fill(x, y, x + 3, y + height, accent);
        context.fill(x + 3, y + height - 1, x + width, y + height, SurveyStyle.BORDER);
        String heading = tracking == null || tracking.data.ecosystem().isEmpty()
                ? "RIVER RESTORATION"
                : tracking.data.ecosystem().toUpperCase(java.util.Locale.ROOT) + " RESTORATION";
        context.drawText(text, heading, x + 12, y + 8, SurveyStyle.GOLD, false);
        int lineY = y + 23;
        for (int i = 0; i < titleLines; i++) {
            context.drawText(text, title.get(i), x + 12, lineY, SurveyStyle.INK, false);
            lineY += 11;
        }
        String progress = task == null
                ? "Waiting for survey"
                : (task.complete() ? "HEALTHY  " : "") + task.current() + " / " + task.required();
        context.drawText(text, text.trimToWidth(progress, inner), x + 12, lineY + 3, accent, false);
        context.fill(x + 12, lineY + 15, x + width - 12, lineY + 18, 0xFF345145);
        if (task != null)
            context.fill(
                    x + 12,
                    lineY + 15,
                    x + 12 + (int) (inner * Math.min(1.0, (double) task.current() / task.required())),
                    lineY + 18,
                    accent);
        lineY += 24;
        for (int i = 0; i < rewardLines; i++) {
            context.drawText(text, reward.get(i), x + 12, lineY, SurveyStyle.GOLD, false);
            lineY += 10;
        }
        if (rewardLines > 0) lineY += 3;
        for (int i = 0; i < instructionLines; i++) {
            context.drawText(text, instructions.get(i), x + 12, lineY, SurveyStyle.MUTED, false);
            lineY += 10;
        }
        if (instructions.size() > instructionLines)
            context.drawText(text, "...", x + width - 20, lineY - 10, SurveyStyle.INK, false);
        if (hasTarget) {
            BlockPos target = task.targets().get(nearestTargetIndex(client.player.getPos()));
            int distance = (int) Math.ceil(client.player.getPos().distanceTo(target.toCenterPos()));
            context.drawText(
                    text,
                    text.trimToWidth("Nearest site: " + distance + " blocks", inner),
                    x + 12,
                    lineY + 4,
                    SurveyStyle.GOLD,
                    false);
            context.drawText(
                    text,
                    text.trimToWidth("X " + target.getX() + "  Y " + target.getY() + "  Z " + target.getZ(), inner),
                    x + 12,
                    lineY + 15,
                    SurveyStyle.MUTED,
                    false);
            lineY += 23;
        }
        for (int i = 0; i < statusLines; i++)
            context.drawText(text, statusText.get(i), x + 12, lineY + 6 + i * 10, SurveyStyle.MUTED, false);
        String key = clearKey == null || clearKey.isUnbound()
                ? "Controls: clear tracking"
                : clearKey.getBoundKeyLocalizedText().getString() + ": stop tracking";
        context.drawText(
                text,
                text.trimToWidth(key, inner),
                x + 12,
                lineY + 18 + Math.max(0, statusLines - 1) * 10,
                SurveyStyle.INK,
                false);
    }
}
