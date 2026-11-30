package dev.riversandroots.client.survey;

import dev.riversandroots.restoration.SurveyCameraControls;
import dev.riversandroots.restoration.SurveyCameraRig;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Shared camera lifetime, pose, world guards and loaded-terrain focus for both planning screens. */
public final class SurveyCameraView implements SurveyCameraControls.View {
    public enum State {
        READY,
        CONTEXT_CHANGED,
        HURT,
        MOVED,
        ANCHOR_MISSING,
        EXPIRED,
        CAMERA_CHANGED
    }

    private final ClientWorld world;
    private final Screen screen;
    private final Entity previousCamera;
    private final Perspective previousPerspective;
    private final boolean previousHudHidden;
    private final MarkerEntity camera;
    private final SurveyCameraRig rig;
    private final Vec3d originalBody;
    private final float originalHealth;
    private final BlockPos anchor;
    private final Supplier<List<BlockPos>> water;
    private int liftTicks;
    private boolean finished;
    String notice = "";

    public SurveyCameraView(
            MinecraftClient client,
            Screen screen,
            SurveyCameraRig.Bounds bounds,
            BlockPos anchor,
            Supplier<List<BlockPos>> water) {
        world = client.world;
        this.screen = screen;
        this.anchor = anchor.toImmutable();
        this.water = water;
        previousCamera = client.getCameraEntity();
        previousPerspective = client.options.getPerspective();
        previousHudHidden = client.options.hudHidden;
        originalBody = client.player.getPos();
        originalHealth = client.player.getHealth();
        camera = new MarkerEntity(EntityType.MARKER, world);
        Vec3d eye = previousCamera == null ? client.player.getCameraPosVec(1) : previousCamera.getCameraPosVec(1);
        camera.refreshPositionAndAngles(eye.x, eye.y, eye.z, client.player.getYaw(), client.player.getPitch());
        copyPrevious(camera);
        rig = new SurveyCameraRig(bounds);
        rig.visibilityDistance(client.options.getClampedViewDistance() * 16.0);
    }

    public ClientWorld world() {
        return world;
    }

    @Override
    public SurveyCameraRig rig() {
        return rig;
    }

    public void activate(MinecraftClient client) {
        client.options.setPerspective(Perspective.FIRST_PERSON);
        client.options.hudHidden = true;
        suppressMovement(client);
        client.setCameraEntity(camera);
    }

    public void framing(SurveyCameraRig.Viewport viewport, double fov, boolean initial) {
        rig.framing(viewport, fov, initial);
        if (initial) home();
    }

    public void bounds(SurveyCameraRig.Bounds next, boolean recenter) {
        rig.bounds(next, recenter);
        if (recenter) focusLoadedOverview();
    }

    public State tick(MinecraftClient client, Block expectedAnchor, long lastPacketAt) {
        if (finished || client.world != world || client.player == null || client.currentScreen != screen)
            return State.CONTEXT_CHANGED;
        if (!client.player.isAlive() || client.player.hurtTime > 0 || client.player.getHealth() < originalHealth)
            return State.HURT;
        if (client.player.hasVehicle()
                || client.player.getPos().squaredDistanceTo(originalBody) > 9
                || client.player.squaredDistanceTo(anchor.toCenterPos()) > 81) return State.MOVED;
        if (!loaded(anchor) || !world.getBlockState(anchor).isOf(expectedAnchor)) return State.ANCHOR_MISSING;
        if (world.getTime() - lastPacketAt > 600) return State.EXPIRED;
        if (client.getCameraEntity() != camera) return State.CAMERA_CHANGED;
        suppressMovement(client);
        copyPrevious(camera);
        rig.visibilityDistance(client.options.getClampedViewDistance() * 16.0);
        var target = rig.pose();
        double ease = ++liftTicks < 24 ? .13 : .28;
        camera.setPosition(
                camera.getX() + (target.x() - camera.getX()) * ease,
                camera.getY() + (target.y() - camera.getY()) * ease,
                camera.getZ() + (target.z() - camera.getZ()) * ease);
        camera.setYaw(camera.getYaw() + (float) SurveyCameraRig.wrap(target.yaw() - camera.getYaw()) * (float) ease);
        camera.setPitch(MathHelper.lerp((float) ease, camera.getPitch(), target.pitch()));
        return State.READY;
    }

    private static void suppressMovement(MinecraftClient client) {
        KeyBinding.unpressAll();
        if (client.player != null) {
            client.player.forwardSpeed = 0;
            client.player.sidewaysSpeed = 0;
        }
    }

    @Override
    public void pan(double forward, double right) {
        rig.pan(forward, right, camera.getYaw());
        notice = "";
    }

    @Override
    public void grab(double deltaX, double deltaY, double frameHeight) {
        rig.grab(deltaX, deltaY, frameHeight, camera.getYaw(), camera.getPitch());
        notice = "";
    }

    @Override
    public void home() {
        rig.home();
        notice = "";
        focusLoadedOverview();
    }

    public boolean loaded(BlockPos pos) {
        return world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4);
    }

    public boolean focusLoaded() {
        return world.isChunkLoaded((int) Math.floor(rig.focusX()) >> 4, (int) Math.floor(rig.focusZ()) >> 4);
    }

    public void focusLoadedOverview() {
        if (focusLoaded()) return;
        BlockPos nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (BlockPos p : water.get())
            if (loaded(p)) {
                double distance = Math.pow(p.getX() + .5 - rig.focusX(), 2) + Math.pow(p.getZ() + .5 - rig.focusZ(), 2);
                if (distance < best) {
                    best = distance;
                    nearest = p;
                }
            }
        if (nearest == null && loaded(anchor)) nearest = anchor;
        if (nearest != null) rig.focus(nearest.getX() + .5, nearest.getZ() + .5);
        notice = "Reach extends beyond loaded terrain. Explore that river section to see it.";
    }

    public boolean focus(BlockPos pos, double maxHeight) {
        if (!loaded(pos)) return false;
        notice = "";
        rig.focus(pos.getX() + .5, pos.getZ() + .5);
        if (rig.height() > maxHeight) rig.zoom(Math.log(rig.height() / maxHeight) / .14);
        return true;
    }

    public void finish(MinecraftClient client) {
        if (finished) return;
        finished = true;
        client.options.setPerspective(previousPerspective);
        client.options.hudHidden = previousHudHidden;
        if (client.getCameraEntity() == camera)
            client.setCameraEntity(
                    client.world == world && previousCamera != null && !previousCamera.isRemoved()
                            ? previousCamera
                            : client.player);
        KeyBinding.unpressAll();
    }

    private static void copyPrevious(Entity entity) {
        entity.prevX = entity.lastRenderX = entity.getX();
        entity.prevY = entity.lastRenderY = entity.getY();
        entity.prevZ = entity.lastRenderZ = entity.getZ();
        entity.prevYaw = entity.getYaw();
        entity.prevPitch = entity.getPitch();
    }
}
