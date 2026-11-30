package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryDockhandModels;
import dev.riversandroots.client.model.FisheryModels;
import dev.riversandroots.fishery.FisheryDockhandEntity;
import dev.riversandroots.fishery.FisheryHandoverGeometry;
import dev.riversandroots.fishery.FisherySocialAnimation;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** A little articulated river worker: looks, gestures and physically receives each catch. */
public final class FisheryDockhandEntityRenderer extends EntityRenderer<FisheryDockhandEntity> {
    public FisheryDockhandEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        shadowRadius = .16F;
    }

    @Override
    public void render(
            FisheryDockhandEntity worker,
            float yaw,
            float delta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light) {
        if (!worker.isInvisible()) {
            float age = worker.age + delta;
            float step = worker.walkingNow() ? MathHelper.sin(age * .45F) : 0;
            float baseHeading = 180 - MathHelper.lerpAngleDegrees(delta, worker.prevYaw, worker.getYaw());
            var social = FisherySocialAnimation.pose(
                    worker.socialType(),
                    worker.socialRole(),
                    worker.socialVariant(),
                    worker.socialAge(delta),
                    worker.socialDuration(),
                    true);
            float turn = worker.socialActive()
                    ? MathHelper.wrapDegrees(worker.socialLookYaw() - baseHeading) * social.attention()
                    : 0;
            var handover = FisherySocialRender.handover(worker, delta);
            Vec3d position = FisherySocialRender.position(worker, delta);
            Vec3d bodyShift = handover == null ? Vec3d.ZERO : handover.frame().workerShift();
            Matrix4f root =
                    new Matrix4f().rotateY((float) Math.toRadians(baseHeading)).translate(0, Math.abs(step) * .008F, 0);
            Vec3d shift = FisherySocialRender.localPoint(
                    new Matrix4f().rotateY((float) Math.toRadians(baseHeading)), bodyShift);
            Matrix4f actor = new Matrix4f(root)
                    .translate((float) shift.x, (float) shift.y, (float) shift.z)
                    .scale(.60F)
                    .translate(0, social.heightPixels() / 16, 0)
                    .rotateY((float) Math.toRadians(turn + social.yaw()))
                    .rotateZ((float) Math.toRadians(social.roll()))
                    .rotateX((float) Math.toRadians(social.pitch()));
            Vec3d heldWorld = handover != null
                    ? handover.frame().fish()
                    : worker.hasCargo()
                            ? FisheryHandoverGeometry.carriedFishPosition(position, baseHeading + turn)
                            : null;
            Vec3d fishLocal =
                    heldWorld == null ? null : FisherySocialRender.localPoint(actor, heldWorld.subtract(position));
            float reach = handover != null ? handover.frame().workerReach() : worker.hasCargo() ? 1 : 0;
            int overlay = OverlayTexture.getUv(0, worker.hurtTime > 0 || worker.deathTime > 0);
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(baseHeading));
            matrices.translate(0, Math.abs(step) * .008, 0);
            // Feet remain on the dock while the torso leans over the edge to receive the fish.
            matrices.push();
            matrices.scale(.60F, .60F, .60F);
            for (int side : new int[] {-1, 1}) {
                matrices.push();
                matrices.translate(side * 1.35 / 16.0, 4 / 16.0, 0);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-side * step * 23));
                FisherySocialRender.model(FisheryDockhandModels.LEG, matrices, consumers, light, overlay);
                matrices.pop();
            }
            matrices.pop();
            matrices.translate(shift.x, shift.y, shift.z);
            matrices.scale(.60F, .60F, .60F);
            matrices.translate(0, social.heightPixels() / 16, 0);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(turn + social.yaw()));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(social.roll()));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(social.pitch()));
            FisherySocialRender.model(FisheryDockhandModels.BODY, matrices, consumers, light, overlay);
            FisheryCrewOutfitRender.body(
                    worker.getCrewPersonality(),
                    worker.getCrewOutfitVariant(),
                    worker.getCrewAccentColor(),
                    true,
                    matrices,
                    consumers,
                    light,
                    overlay);
            for (int side : new int[] {-1, 1}) {
                float arm = worker.hasCargo() ? 68 : side * step * 25;
                float armRoll = side * 8;
                if (worker.socialActive()) {
                    arm = side < 0 ? social.leftArmPitch() : social.rightArmPitch();
                    armRoll = side < 0 ? social.leftArmRoll() : social.rightArmRoll();
                } else if (worker.activity() == FisheryDockhandEntity.UNLOADING)
                    arm = 48 + MathHelper.sin(age * .16F) * 16;
                FisherySocialRender.arm(
                        matrices,
                        consumers,
                        light,
                        overlay,
                        new Vec3d(side * 3.35 / 16, 7.4 / 16, 0),
                        1,
                        1,
                        arm,
                        armRoll,
                        fishLocal,
                        reach,
                        side);
            }
            matrices.push();
            matrices.translate(0, 8.0 / 16, 0);
            float quietLook = (float) Math.sin(age * .025 + (worker.getUuid().getLeastSignificantBits() & 255)) * 5;
            matrices.multiply(
                    RotationAxis.POSITIVE_Y.rotationDegrees(social.headYaw() + quietLook * (1 - social.attention())));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(social.headPitch()));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(social.headRoll()));
            FisherySocialRender.model(FisheryDockhandModels.HEAD, matrices, consumers, light, overlay);
            FisheryCrewOutfitRender.head(
                    worker.getCrewPersonality(),
                    worker.getCrewAccentColor(),
                    true,
                    matrices,
                    consumers,
                    light,
                    overlay);
            if (social.annoyed() > .01)
                for (int side : new int[] {-1, 1}) {
                    matrices.push();
                    matrices.translate(side * .53 / 16, (2.38 - .43 * social.annoyed()) / 16, -3.34 / 16);
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side * 23 * social.annoyed()));
                    FisherySocialRender.model(FisheryModels.CREW_BROW, matrices, consumers, light, overlay);
                    matrices.pop();
                }
            matrices.pop();
            matrices.pop();
            if (heldWorld != null) {
                ItemStack fish = handover == null ? worker.carriedStack() : handover.stack();
                Vec3d offset = heldWorld.subtract(position);
                float heading =
                        handover == null ? baseHeading + turn : handover.frame().heading();
                float scale = handover == null ? .216F : handover.frame().scale();
                float angle = handover == null ? 25 : handover.frame().angle();
                matrices.push();
                matrices.translate(offset.x, offset.y, offset.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(heading));
                if (FisheryCargoRender.isParcel(fish))
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(angle));
                else {
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(
                            handover == null ? 90 : handover.frame().pitch()));
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(angle));
                }
                matrices.scale(scale, scale, scale);
                FisheryCargoRender.render(fish, matrices, consumers, light, overlay, worker, worker.getId());
                matrices.pop();
            }
        }
        super.render(worker, yaw, delta, matrices, consumers, light);
    }

    @Override
    public Identifier getTexture(FisheryDockhandEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}
