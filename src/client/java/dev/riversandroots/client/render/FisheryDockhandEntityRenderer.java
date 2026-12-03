package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryDockhandModels;
import dev.riversandroots.client.model.FisheryModels;
import dev.riversandroots.fishery.CarrierPose;
import dev.riversandroots.fishery.FisheryContactGeometry;
import dev.riversandroots.fishery.FisheryDockhandEntity;
import dev.riversandroots.fishery.FisheryHandoverGeometry;
import dev.riversandroots.fishery.FisheryIdleAnimation;
import dev.riversandroots.fishery.FisherySocialAnimation;
import dev.riversandroots.fishery.FisherySocialState;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** A little articulated Cogling: looks, gestures, fidgets while it waits and physically receives each catch. */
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
            // Idle gestures blend in under the social layer: a greeting smoothly takes over a yawn.
            var clock = worker.idleClock();
            long time = worker.getWorld().getTime();
            var idle = FisheryIdleAnimation.pose(clock.moment(worker.getUuid(), time, delta));
            float k = clock.blend(delta) * (1 - social.attention());
            float bodyPitch = social.pitch() + idle.pitch() * k, bodyRoll = social.roll() + idle.roll() * k;
            float bodyYaw = social.yaw() + idle.yaw() * k;
            float lift = social.heightPixels() + idle.heightPixels() * k;
            boolean folded = idle.folded() && k > .9F;
            var handover = FisherySocialRender.handover(worker, delta);
            // A Carrier's Hut Cogling walks with its load in one of its carrying poses instead of at arm's length,
            // and keeps it there through a wave or a squabble; only passing the load over holds it out in front.
            ItemStack load = worker.carriedStack();
            boolean passing = worker.socialActive() && worker.socialType() == FisherySocialState.PASS_LOAD;
            CarrierPose carry = handover == null && worker.isPorter() && !passing
                    ? CarrierPose.of(load, worker.getCrewPersonality(), worker.getUuid())
                    : null;
            CarrierPoseRender.Frame carryFrame = carry == null ? null : CarrierPoseRender.frame(carry, age, step);
            if (carryFrame != null) {
                bodyPitch += carryFrame.bodyPitch();
                bodyRoll += carryFrame.bodyRoll();
            }
            Vec3d position = FisherySocialRender.position(worker, delta);
            // Hugs, high fives, handshakes and passing a load: hands meet the partner's, not thin air.
            Entity partner = worker.socialActive() && social.contact() > .001F
                    ? worker.getWorld().getEntityById(worker.socialPartnerId())
                    : null;
            var touch = partner instanceof FisheryDockhandEntity mate
                    ? FisheryContactGeometry.of(
                            worker.socialType(), social, position, FisherySocialRender.position(mate, delta))
                    : null;
            Vec3d bodyShift =
                    handover != null ? handover.frame().workerShift() : touch != null ? touch.shift() : Vec3d.ZERO;
            Matrix4f root =
                    new Matrix4f().rotateY((float) Math.toRadians(baseHeading)).translate(0, Math.abs(step) * .008F, 0);
            Vec3d shift = FisherySocialRender.localPoint(
                    new Matrix4f().rotateY((float) Math.toRadians(baseHeading)), bodyShift);
            Matrix4f actor = new Matrix4f(root)
                    .translate((float) shift.x, (float) shift.y, (float) shift.z)
                    .scale(.60F)
                    .translate(0, lift / 16, 0)
                    .rotateY((float) Math.toRadians(turn + bodyYaw))
                    .rotateZ((float) Math.toRadians(bodyRoll))
                    .rotateX((float) Math.toRadians(bodyPitch));
            Vec3d heldWorld = handover != null
                    ? handover.frame().fish()
                    : worker.hasCargo() && carry == null
                            ? passing && touch != null
                                    ? touch.load(
                                            FisheryHandoverGeometry.carriedFishPosition(position, baseHeading + turn))
                                    : FisheryHandoverGeometry.carriedFishPosition(position, baseHeading + turn)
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
                float legLift = (side < 0 ? idle.leftLegLift() : idle.rightLegLift()) * k;
                float legPitch = (side < 0 ? idle.leftLegPitch() : idle.rightLegPitch()) * k;
                matrices.push();
                matrices.translate(side * 1.35 / 16.0, (4 + legLift) / 16.0, 0);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-side * step * 23 + legPitch));
                FisherySocialRender.model(FisheryDockhandModels.LEG, matrices, consumers, light, overlay);
                matrices.pop();
            }
            matrices.pop();
            matrices.translate(shift.x, shift.y, shift.z);
            matrices.scale(.60F, .60F, .60F);
            matrices.translate(0, lift / 16, 0);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(turn + bodyYaw));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(bodyRoll));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(bodyPitch));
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
            if (carry != null)
                CarrierPoseRender.load(carry, carryFrame, load, age, matrices, consumers, light, overlay, worker);
            // A gesture led by a hand that is holding the load is made with the other hand instead.
            boolean swap = false;
            if (carry != null && worker.socialActive()) {
                boolean leadRight = (social.contactHands() & FisherySocialAnimation.Pose.RIGHT_HAND) != 0
                        || Math.abs(social.rightArmPitch()) >= Math.abs(social.leftArmPitch());
                swap = leadRight ? carry.rightBusy() && !carry.leftBusy() : carry.leftBusy() && !carry.rightBusy();
            }
            if (carry != null)
                for (int side : new int[] {-1, 1}) {
                    var arm = side < 0 ? carryFrame.left() : carryFrame.right();
                    boolean busy = side < 0 ? carry.leftBusy() : carry.rightBusy();
                    Vec3d hand = arm.hand();
                    float pitch = arm.pitch(), roll = arm.roll(), reachTo = hand == null ? 0 : 1;
                    Vec3d target = hand == null ? null : hand.subtract(side * .065, 0, 0);
                    if (!busy && worker.socialActive()) {
                        boolean right = swap ? side < 0 : side > 0;
                        pitch = right ? social.rightArmPitch() : social.leftArmPitch();
                        roll = right ? social.rightArmRoll() : social.leftArmRoll();
                        if (swap) roll = -roll;
                        Vec3d meet = touch == null ? null : touch.hand(right);
                        target = meet == null ? null : FisherySocialRender.localPoint(actor, meet.subtract(position));
                        reachTo = meet == null ? 0 : social.contact();
                    }
                    FisherySocialRender.arm(
                            matrices,
                            consumers,
                            light,
                            overlay,
                            CarrierPoseRender.shoulder(side),
                            1,
                            1,
                            pitch,
                            roll,
                            target,
                            reachTo,
                            side);
                }
            else if (folded) {
                // The folded part hangs from the shoulder line and swings up to the arms' approach angle.
                matrices.push();
                matrices.translate(0, 7.4 / 16, 0);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(FisheryIdleAnimation.FOLD_PITCH));
                FisherySocialRender.model(FisheryDockhandModels.FOLDED_ARMS, matrices, consumers, light, overlay);
                matrices.pop();
            } else
                for (int side : new int[] {-1, 1}) {
                    float arm = worker.hasCargo() ? 68 : side * step * 25;
                    float armRoll = side * 8;
                    if (worker.socialActive()) {
                        arm = side < 0 ? social.leftArmPitch() : social.rightArmPitch();
                        armRoll = side < 0 ? social.leftArmRoll() : social.rightArmRoll();
                    } else if (worker.activity() == FisheryDockhandEntity.UNLOADING)
                        arm = 48 + MathHelper.sin(age * .16F) * 16;
                    arm = MathHelper.lerp(k, arm, side < 0 ? idle.leftArmPitch() : idle.rightArmPitch());
                    armRoll = MathHelper.lerp(k, armRoll, side < 0 ? idle.leftArmRoll() : idle.rightArmRoll());
                    Vec3d target = fishLocal;
                    float reachTo = reach;
                    Vec3d meet = touch == null || heldWorld != null ? null : touch.hand(side > 0);
                    if (meet != null) {
                        target = FisherySocialRender.localPoint(actor, meet.subtract(position));
                        reachTo = social.contact();
                    }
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
                            target,
                            reachTo,
                            side);
                }
            matrices.push();
            matrices.translate(0, 8.0 / 16, 0);
            float quietLook = (float) Math.sin(age * .025 + (worker.getUuid().getLeastSignificantBits() & 255)) * 5;
            quietLook *= (1 - social.attention()) * (1 - idle.weight() * k);
            float carryYaw = carryFrame == null ? 0 : carryFrame.headYaw();
            float carryPitch = carryFrame == null ? 0 : carryFrame.headPitch();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(
                    social.headYaw() + quietLook + idle.headYaw() * k + carryYaw));
            matrices.multiply(
                    RotationAxis.POSITIVE_X.rotationDegrees(social.headPitch() + idle.headPitch() * k + carryPitch));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(social.headRoll() + idle.headRoll() * k));
            FisherySocialRender.model(FisheryDockhandModels.HEAD, matrices, consumers, light, overlay);
            // A blink every few seconds; sleepy or unimpressed gestures droop the lid part-way.
            float lids = Math.max(idle.eyelids() * k, FisheryIdleAnimation.blink(worker.getUuid(), time + delta));
            if (lids > .02F && worker.deathTime == 0) {
                matrices.push();
                matrices.translate(0, 2.25 / 16, -3.3 / 16);
                matrices.scale(1, Math.min(1, lids), 1);
                FisherySocialRender.model(FisheryDockhandModels.EYELID, matrices, consumers, light, overlay);
                matrices.pop();
            }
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
