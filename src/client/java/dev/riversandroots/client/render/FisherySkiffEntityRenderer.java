package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryModels;
import dev.riversandroots.client.model.RiverkeeperPennantModels;
import dev.riversandroots.fishery.FisheryContent;
import dev.riversandroots.fishery.FisheryCrewAnimation;
import dev.riversandroots.fishery.FisheryMooringGeometry;
import dev.riversandroots.fishery.FisherySkiffEntity;
import dev.riversandroots.fishery.FisherySocialAnimation;
import dev.riversandroots.riverkeeper.RiverkeeperPennantAnimation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/**
 * Three physical craft share the same small crew and contact transforms, but have distinct hulls and livery: the
 * fishing skiff, the Transport Skiff and the Cargo Wagon, which rolls on four spoked wheels instead of paddling.
 */
public final class FisherySkiffEntityRenderer extends EntityRenderer<FisherySkiffEntity> {
    private final BlockRenderManager blocks;

    private static final float WAGON_WHEEL_X = .42F,
            WAGON_WHEEL_Y = -.16F,
            WAGON_WHEEL_Z = .234F,
            WAGON_WHEEL_SCALE = .7407F;

    public FisherySkiffEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        blocks = context.getBlockRenderManager();
        shadowRadius = .30F;
        shadowOpacity = .4F;
    }

    @Override
    public void render(
            FisherySkiffEntity skiff,
            float yaw,
            float delta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light) {
        int overlay = OverlayTexture.getUv(0, skiff.hurtTime > 0 || skiff.deathTime > 0);
        boolean transport = skiff.isTransportSkiff(), wagon = skiff.isWagon();
        shadowRadius = wagon ? .44F : transport ? .39F : .30F;
        float wheel = skiff.wheelAngle(delta), rod = skiff.rodAngle(delta), lift = skiff.catchLift(delta);
        float heading = MathHelper.lerpAngleDegrees(delta, skiff.prevYaw, skiff.getYaw());
        float roll = skiff.hullRock(delta);
        if (skiff.hurtTime > 0)
            roll += (float) Math.sin((skiff.hurtTime - delta) * 1.8) * (skiff.hurtTime - delta) * .45F;
        var handover = skiff.hasCrew() ? FisherySocialRender.handover(skiff, delta) : null;
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(heading));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(roll));
        if (skiff.deathTime > 0)
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(Math.min(65, (skiff.deathTime + delta) * 3)));
        float hullScale = transport ? .75F : .60F;
        matrices.push();
        matrices.scale(hullScale, hullScale, hullScale);
        matrices.translate(-.5, 0, -.5);
        model(
                wagon ? FisheryModels.WAGON : transport ? FisheryModels.TRANSPORT_SKIFF : FisheryModels.SKIFF,
                matrices,
                consumers,
                light,
                overlay);
        matrices.pop();
        pennant(skiff, delta, matrices, consumers, light, overlay);
        if (skiff.hasCrew()) crew(skiff, delta, heading, roll, handover, matrices, consumers, light, overlay);
        // Wagon wheels reach down to the ground below the entity's ride height (art/wagon_transport_assets.py).
        if (wagon)
            for (int side : new int[] {-1, 1})
                for (int end : new int[] {-1, 1}) {
                    matrices.push();
                    matrices.translate(side * WAGON_WHEEL_X, WAGON_WHEEL_Y, end * WAGON_WHEEL_Z);
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(wheel));
                    matrices.scale(WAGON_WHEEL_SCALE, WAGON_WHEEL_SCALE, WAGON_WHEEL_SCALE);
                    model(FisheryModels.WAGON_WHEEL, matrices, consumers, light, overlay);
                    matrices.pop();
                }
        for (int side : wagon ? new int[0] : new int[] {-1, 1}) {
            matrices.push();
            matrices.translate(side * (transport ? .405 : .28), transport ? .09 : .08, transport ? .05 : .035);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(wheel));
            float wheelScale = transport ? .48F : .45F;
            matrices.scale(wheelScale, wheelScale, wheelScale);
            model(transport ? FisheryModels.TRANSPORT_WHEEL : FisheryModels.WHEEL, matrices, consumers, light, overlay);
            matrices.pop();
        }
        if (skiff.hasCrew() && !transport) {
            matrices.push();
            matrices.translate(0, .17, -.13);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-rod));
            matrices.scale(.65F, .65F, .65F);
            model(FisheryModels.ROD, matrices, consumers, light, overlay);
            matrices.pop();
        }
        if (skiff.hasCrew() && !transport && skiff.fishing()) {
            double angle = Math.toRadians(rod);
            Vec3d tip = new Vec3d(0, .17 + Math.cos(angle) * .4875, -.13 - Math.sin(angle) * .4875);
            Vec3d bobber = new Vec3d(
                    .035,
                    -.005
                            + Math.sin((skiff.age + delta + (skiff.getUuid().getLeastSignificantBits() & 255)) * .12)
                                    * .008,
                    -.42);
            fishingLine(matrices, consumers, tip, bobber);
            matrices.push();
            matrices.translate(bobber.x, bobber.y, bobber.z);
            model(FisheryModels.BOBBER, matrices, consumers, light, overlay);
            matrices.pop();
        }
        boolean pair = !skiff.visibleCargoFish(0).isEmpty()
                && !skiff.visibleCargoFish(1).isEmpty();
        if (handover != null) pair = handover.worker().handoverPair();
        for (int slot = 0; slot < 2; slot++)
            if (!skiff.visibleCargoFish(slot).isEmpty()) {
                if (handover != null
                        && ItemStack.areItemsAndComponentsEqual(skiff.visibleCargoFish(slot), handover.stack()))
                    continue;
                int traySlot = handover != null && pair ? 1 - handover.worker().handoverSourceSlot() : slot;
                var cargoPose = FisheryCrewAnimation.cargo(traySlot, pair, lift);
                matrices.push();
                matrices.translate(cargoPose.x(), cargoPose.y(), cargoPose.z());
                boolean parcel = FisheryCargoRender.isParcel(skiff.visibleCargoFish(slot));
                if (parcel) matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(cargoPose.angle()));
                else {
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90));
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(cargoPose.angle()));
                }
                matrices.scale(cargoPose.scale(), cargoPose.scale(), cargoPose.scale());
                FisheryCargoRender.render(
                        skiff.visibleCargoFish(slot), matrices, consumers, light, overlay, skiff, skiff.getId() + slot);
                matrices.pop();
            }
        matrices.pop();
        mooringRope(skiff, delta, heading, roll, matrices, consumers, light, overlay);
        super.render(skiff, yaw, delta, matrices, consumers, light);
    }

    private void crew(
            FisherySkiffEntity skiff,
            float delta,
            float heading,
            float hullRoll,
            FisherySocialRender.Handover handover,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        var pose = skiff.collisionActive()
                ? FisheryCrewAnimation.reaction(
                        skiff.collisionAge(delta),
                        skiff.collisionDuration(),
                        skiff.collisionVariant(),
                        skiff.collisionSide())
                : FisheryCrewAnimation.idle(skiff.age + delta, skiff.getUuid().getLeastSignificantBits());
        float headPitch = 0;
        if (!skiff.collisionActive() && skiff.socialActive()) {
            var social = FisherySocialAnimation.pose(
                    skiff.socialType(),
                    skiff.socialRole(),
                    skiff.socialVariant(),
                    skiff.socialAge(delta),
                    skiff.socialDuration(),
                    false);
            float turn = MathHelper.wrapDegrees(skiff.socialLookYaw() - heading) * social.attention();
            headPitch = social.headPitch();
            pose = new FisheryCrewAnimation.Pose(
                    social.pitch(),
                    social.roll(),
                    turn + social.yaw(),
                    social.heightPixels(),
                    social.headYaw() + pose.headYaw() * (1 - social.attention()),
                    social.headRoll(),
                    social.leftArmPitch(),
                    social.rightArmPitch(),
                    social.leftArmRoll(),
                    social.rightArmRoll(),
                    social.annoyed());
        }
        Matrix4f hull =
                new Matrix4f().rotateY((float) Math.toRadians(heading)).rotateZ((float) Math.toRadians(hullRoll));
        Vec3d shift = handover == null
                ? Vec3d.ZERO
                : FisherySocialRender.localPoint(hull, handover.frame().boatShift());
        double baseY = .6 * 3.5 / 16, baseZ = .6 * .5 / 16;
        Matrix4f actor = new Matrix4f(hull)
                .translate((float) shift.x, (float) (baseY + shift.y), (float) (baseZ + shift.z))
                .scale(.60F)
                .translate(0, pose.heightPixels() / 16, 0)
                .rotateY((float) Math.toRadians(pose.yaw()))
                .rotateZ((float) Math.toRadians(pose.roll()))
                .rotateX((float) Math.toRadians(pose.pitch()));
        Vec3d fishLocal = handover == null
                ? null
                : FisherySocialRender.localPoint(
                        actor, handover.frame().fish().subtract(FisherySocialRender.position(skiff, delta)));
        matrices.push();
        matrices.translate(shift.x, baseY + shift.y, baseZ + shift.z);
        matrices.scale(.60F, .60F, .60F);
        matrices.translate(0, pose.heightPixels() / 16, 0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pose.yaw()));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pose.roll()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pose.pitch()));
        model(FisheryModels.CREW_BODY, matrices, consumers, light, overlay);
        FisheryCrewOutfitRender.body(
                skiff.getCrewPersonality(),
                skiff.getCrewOutfitVariant(),
                skiff.getCrewAccentColor(),
                false,
                matrices,
                consumers,
                light,
                overlay);
        for (int side : new int[] {-1, 1}) {
            FisherySocialRender.arm(
                    matrices,
                    consumers,
                    light,
                    overlay,
                    new Vec3d(side * 3.05 / 16, 3.15 / 16, 0),
                    .72F,
                    .94F,
                    side < 0 ? pose.leftArmPitch() : pose.rightArmPitch(),
                    side < 0 ? pose.leftArmRoll() : pose.rightArmRoll(),
                    fishLocal,
                    handover == null ? 0 : handover.frame().boatReach(),
                    side);
        }
        matrices.push();
        matrices.translate(0, 4.0 / 16, 0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pose.headYaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(headPitch));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pose.headRoll()));
        model(FisheryModels.CREW_HEAD, matrices, consumers, light, overlay);
        FisheryCrewOutfitRender.head(
                skiff.getCrewPersonality(), skiff.getCrewAccentColor(), false, matrices, consumers, light, overlay);
        if (pose.annoyed() > .01)
            for (int side : new int[] {-1, 1}) {
                matrices.push();
                matrices.translate(side * .53 / 16, (2.38 - .43 * pose.annoyed()) / 16, -2.94 / 16);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * 23 * pose.annoyed()));
                model(FisheryModels.CREW_BROW, matrices, consumers, light, overlay);
                matrices.pop();
            }
        matrices.pop();
        matrices.pop();
    }

    private void pennant(
            FisherySkiffEntity skiff,
            float delta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        if (!skiff.hasPennant()) return;
        var pose = RiverkeeperPennantAnimation.pose(
                skiff.age + delta,
                skiff.getUuid().getLeastSignificantBits() ^ skiff.getUuid().getMostSignificantBits(),
                !skiff.docked());
        int color = skiff.pennantColor();
        matrices.push();
        // The cargo livery moves its pennant above the port stern barrel, clear of its jib and rope.
        if (skiff.isWagon()) matrices.translate(-.211, .342, .248);
        else if (skiff.isTransportSkiff()) matrices.translate(-.26, .35, .35);
        else
            matrices.translate(
                    RiverkeeperPennantAnimation.MAST_X,
                    RiverkeeperPennantAnimation.MAST_Y,
                    RiverkeeperPennantAnimation.MAST_Z);
        model(RiverkeeperPennantModels.MAST, matrices, consumers, light, overlay);
        matrices.translate(0, RiverkeeperPennantAnimation.CLOTH_Y, RiverkeeperPennantAnimation.CLOTH_Z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pose.root()));
        tintedModel(RiverkeeperPennantModels.ROOT, color, matrices, consumers, light, overlay);
        model(RiverkeeperPennantModels.EMBLEM, matrices, consumers, light, overlay);
        matrices.translate(0, 0, RiverkeeperPennantAnimation.PANEL_LENGTH);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pose.middle()));
        tintedModel(RiverkeeperPennantModels.MIDDLE, color, matrices, consumers, light, overlay);
        matrices.translate(0, 0, RiverkeeperPennantAnimation.PANEL_LENGTH);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pose.tip()));
        tintedModel(RiverkeeperPennantModels.TIP, color, matrices, consumers, light, overlay);
        matrices.pop();
    }

    private static void mooringRope(
            FisherySkiffEntity skiff,
            float delta,
            float heading,
            float roll,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        Vec3d anchor = skiff.mooringAnchor();
        if (anchor == null || !skiff.getWorld().isChunkLoaded(net.minecraft.util.math.BlockPos.ofFloored(anchor)))
            return;
        Vec3d position = new Vec3d(
                MathHelper.lerp(delta, skiff.lastRenderX, skiff.getX()),
                MathHelper.lerp(delta, skiff.lastRenderY, skiff.getY()),
                MathHelper.lerp(delta, skiff.lastRenderZ, skiff.getZ()));
        Vec3d start = skiff.isTransportSkiff()
                ? transportCleat(heading, roll)
                : FisheryMooringGeometry.cleatAttachment(heading, roll);
        Vec3d end = anchor.subtract(position);
        double distance = start.distanceTo(end);
        if (distance > 4 || distance < .05) return;
        Sprite sprite = MinecraftClient.getInstance()
                .getBakedModelManager()
                .getAtlas(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE)
                .getSprite(dev.riversandroots.RiversAndRoots.id("block/fishery_rope"));
        VertexConsumer vertices =
                consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE));
        FisheryMooringGeometry.emit(start, end, (a, b, c, d, normal) -> {
            ropeVertex(vertices, matrices, sprite, a, 0, 0, normal, light, overlay);
            ropeVertex(vertices, matrices, sprite, b, 1, 0, normal, light, overlay);
            ropeVertex(vertices, matrices, sprite, c, 1, .25F, normal, light, overlay);
            ropeVertex(vertices, matrices, sprite, d, 0, .25F, normal, light, overlay);
        });
    }

    private static Vec3d transportCleat(float heading, float roll) {
        // The larger cargo hull's actual stern cleat, beyond its storage and crane.
        double r = Math.toRadians(roll), h = Math.toRadians(heading);
        double x = -.17 * Math.sin(r), y = .17 * Math.cos(r), z = .42;
        return new Vec3d(x * Math.cos(h) + z * Math.sin(h), y, z * Math.cos(h) - x * Math.sin(h));
    }

    private static void ropeVertex(
            VertexConsumer out,
            MatrixStack matrices,
            Sprite sprite,
            Vec3d point,
            float u,
            float v,
            Vec3d normal,
            int light,
            int overlay) {
        out.vertex(matrices.peek(), (float) point.x, (float) point.y, (float) point.z)
                .color(255, 255, 255, 255)
                .texture(sprite.getFrameU(u), sprite.getFrameV(v))
                .overlay(overlay)
                .light(light)
                .normal(matrices.peek(), (float) normal.x, (float) normal.y, (float) normal.z);
    }

    private void model(Identifier id, MatrixStack matrices, VertexConsumerProvider consumers, int light, int overlay) {
        tintedModel(id, 0xFFFFFF, matrices, consumers, light, overlay);
    }

    private void tintedModel(
            Identifier id, int color, MatrixStack matrices, VertexConsumerProvider consumers, int light, int overlay) {
        var model = MinecraftClient.getInstance().getBakedModelManager().getModel(id);
        blocks.getModelRenderer()
                .render(
                        matrices.peek(),
                        consumers.getBuffer(RenderLayer.getSolid()),
                        FisheryContent.FISHERIES.getFirst().getDefaultState(),
                        model,
                        ((color >> 16) & 255) / 255F,
                        ((color >> 8) & 255) / 255F,
                        (color & 255) / 255F,
                        light,
                        overlay);
    }

    private static void fishingLine(MatrixStack matrices, VertexConsumerProvider consumers, Vec3d start, Vec3d end) {
        VertexConsumer lines = consumers.getBuffer(RenderLayer.getLines());
        for (int i = 0; i < 10; i++) {
            Vec3d a = linePoint(start, end, i / 10.0),
                    b = linePoint(start, end, (i + 1) / 10.0),
                    normal = b.subtract(a).normalize();
            lines.vertex(matrices.peek(), (float) a.x, (float) a.y, (float) a.z)
                    .color(155, 143, 112, 255)
                    .normal(matrices.peek(), (float) normal.x, (float) normal.y, (float) normal.z);
            lines.vertex(matrices.peek(), (float) b.x, (float) b.y, (float) b.z)
                    .color(155, 143, 112, 255)
                    .normal(matrices.peek(), (float) normal.x, (float) normal.y, (float) normal.z);
        }
    }

    private static Vec3d linePoint(Vec3d a, Vec3d b, double t) {
        return a.lerp(b, t).add(0, -Math.sin(t * Math.PI) * .035, 0);
    }

    @Override
    public Identifier getTexture(FisherySkiffEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}
