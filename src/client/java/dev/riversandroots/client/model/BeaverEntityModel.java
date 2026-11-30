package dev.riversandroots.client.model;

import dev.riversandroots.beaver.BeaverEntity;
import net.minecraft.client.model.*;
import net.minecraft.client.render.entity.model.SinglePartEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Vector3f;

/** Original beaver mesh; timber is a separate feature using the supplied dam/lodge asset. */
public final class BeaverEntityModel extends SinglePartEntityModel<BeaverEntity> {
    public static final float MODEL_SCALE = .8f;
    private final ModelPart root, modelRoot, body, head, tail, leftFront, rightFront, leftBack, rightBack, sleepLids;

    public BeaverEntityModel(ModelPart root) {
        this.root = root;
        modelRoot = root.getChild("modelRoot");
        body = modelRoot.getChild("body");
        head = body.getChild("head");
        tail = body.getChild("tail");
        sleepLids = head.getChild("sleepLids");
        leftFront = body.getChild("leftFront");
        rightFront = body.getChild("rightFront");
        leftBack = body.getChild("leftBack");
        rightBack = body.getChild("rightBack");
    }

    public static TexturedModelData getTexturedModelData() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        ModelPartData modelRoot = root.addChild("modelRoot", ModelPartBuilder.create(), ModelTransform.pivot(0, 24, 0));
        ModelPartData body = modelRoot.addChild(
                "body",
                ModelPartBuilder.create()
                        .uv(0, 0)
                        .cuboid(-6.0000F, -5.0000F, -7.0000F, 12.0000F, 9.0000F, 15.0000F)
                        .uv(0, 28)
                        .cuboid(-5.5000F, -4.0000F, 5.0000F, 11.0000F, 8.0000F, 4.0000F)
                        .uv(0, 42)
                        .cuboid(-5.0000F, -3.0000F, -8.0000F, 10.0000F, 7.0000F, 4.0000F),
                ModelTransform.pivot(0.0000F, -7.0000F, 0.0000F));
        ModelPartData head = body.addChild(
                "head",
                ModelPartBuilder.create()
                        .uv(64, 0)
                        .cuboid(-4.0000F, -4.0000F, -5.0000F, 8.0000F, 7.0000F, 7.0000F)
                        .uv(64, 16)
                        .cuboid(1.0000F, -0.5000F, -6.5000F, 3.5000F, 3.0000F, 3.0000F)
                        .uv(64, 16)
                        .cuboid(-4.5000F, -0.5000F, -6.5000F, 3.5000F, 3.0000F, 3.0000F)
                        .uv(106, 0)
                        .cuboid(-1.7000F, -1.0000F, -7.1000F, 3.4000F, 1.8000F, 1.1000F)
                        .uv(96, 8)
                        .cuboid(2.0000F, -6.0000F, -0.5000F, 2.5000F, 3.0000F, 2.0000F)
                        .uv(96, 8)
                        .cuboid(-4.5000F, -6.0000F, -0.5000F, 2.5000F, 3.0000F, 2.0000F)
                        .uv(106, 0)
                        .cuboid(3.9100F, -2.5000F, -3.8000F, 0.3000F, 1.4000F, 1.6000F)
                        .uv(106, 0)
                        .cuboid(-4.2100F, -2.5000F, -3.8000F, 0.3000F, 1.4000F, 1.6000F)
                        .uv(112, 16)
                        .cuboid(4.2200F, -2.4000F, -3.5000F, 0.0400F, 0.4500F, 0.4000F)
                        .uv(112, 16)
                        .cuboid(-4.2600F, -2.4000F, -3.5000F, 0.0400F, 0.4500F, 0.4000F)
                        .uv(112, 24)
                        .cuboid(0.1200F, 1.1000F, -6.6000F, 1.3500F, 2.4000F, 0.9000F)
                        .uv(112, 24)
                        .cuboid(-1.4700F, 1.1000F, -6.6000F, 1.3500F, 2.4000F, 0.9000F),
                ModelTransform.pivot(0.0000F, -1.0000F, -7.0000F));
        head.addChild(
                "sleepLids",
                ModelPartBuilder.create()
                        .uv(0, 0)
                        .cuboid(4.24F, -2.65F, -3.95F, .08F, 1.65F, 1.9F)
                        .uv(0, 0)
                        .cuboid(-4.32F, -2.65F, -3.95F, .08F, 1.65F, 1.9F),
                ModelTransform.NONE);
        ModelPartData tail = body.addChild(
                "tail",
                ModelPartBuilder.create()
                        .uv(0, 64)
                        .cuboid(-4.5000F, -0.4000F, 0.0000F, 9.0000F, 1.7000F, 12.0000F)
                        .uv(0, 80)
                        .cuboid(-3.5000F, -0.4000F, 12.0000F, 7.0000F, 1.7000F, 2.0000F),
                ModelTransform.pivot(0.0000F, 3.0000F, 7.0000F));
        ModelPartData leftFront = body.addChild(
                "leftFront",
                ModelPartBuilder.create()
                        .uv(64, 32)
                        .cuboid(-1.5000F, 0.0000F, -1.5000F, 3.0000F, 4.0000F, 3.0000F)
                        .uv(80, 32)
                        .cuboid(-1.7000F, 3.0000F, -2.7000F, 3.4000F, 1.0000F, 4.0000F),
                ModelTransform.pivot(4.0000F, 3.0000F, -5.0000F));
        ModelPartData rightFront = body.addChild(
                "rightFront",
                ModelPartBuilder.create()
                        .uv(64, 32)
                        .cuboid(-1.5000F, 0.0000F, -1.5000F, 3.0000F, 4.0000F, 3.0000F)
                        .uv(80, 32)
                        .cuboid(-1.7000F, 3.0000F, -2.7000F, 3.4000F, 1.0000F, 4.0000F),
                ModelTransform.pivot(-4.0000F, 3.0000F, -5.0000F));
        ModelPartData leftBack = body.addChild(
                "leftBack",
                ModelPartBuilder.create()
                        .uv(64, 44)
                        .cuboid(-2.0000F, 0.0000F, -2.0000F, 4.0000F, 3.5000F, 4.0000F)
                        .uv(80, 44)
                        .cuboid(-2.5000F, 3.0000F, -3.0000F, 5.0000F, 1.0000F, 5.0000F),
                ModelTransform.pivot(4.5000F, 3.0000F, 5.0000F));
        ModelPartData rightBack = body.addChild(
                "rightBack",
                ModelPartBuilder.create()
                        .uv(64, 44)
                        .cuboid(-2.0000F, 0.0000F, -2.0000F, 4.0000F, 3.5000F, 4.0000F)
                        .uv(80, 44)
                        .cuboid(-2.5000F, 3.0000F, -3.0000F, 5.0000F, 1.0000F, 5.0000F),
                ModelTransform.pivot(-4.5000F, 3.0000F, 5.0000F));
        return TexturedModelData.of(data, 128, 128);
    }

    @Override
    public ModelPart getPart() {
        return root;
    }

    @Override
    public void setAngles(BeaverEntity e, float limbAngle, float limbDistance, float age, float yaw, float pitch) {
        setPose(e.activity(), e.timberLoad(), e.isTouchingWater(), limbAngle, limbDistance, age, yaw, pitch);
    }
    /** Also used by the client geometry probe, so its poses execute the real animation path. */
    void setPose(
            int activity,
            int timberLoad,
            boolean inWater,
            float limbAngle,
            float limbDistance,
            float age,
            float yaw,
            float pitch) {
        root.traverse().forEach(ModelPart::resetTransform);
        modelRoot.xScale = modelRoot.yScale = modelRoot.zScale = MODEL_SCALE;
        body.xScale = body.yScale = body.zScale = 1;
        head.xScale = head.yScale = head.zScale = 1;
        sleepLids.visible = false;
        head.yaw = MathHelper.clamp(yaw, -35, 35) * MathHelper.RADIANS_PER_DEGREE;
        head.pitch = MathHelper.clamp(pitch, -25, 25) * MathHelper.RADIANS_PER_DEGREE;
        float stride = limbAngle * 1.5f, amount = Math.min(.65f, limbDistance * 1.3f);
        leftFront.pitch = rightBack.pitch = MathHelper.cos(stride) * amount;
        rightFront.pitch = leftBack.pitch = MathHelper.cos(stride + MathHelper.PI) * amount;
        tail.yaw = MathHelper.sin(age * .055f) * .07f;
        body.roll = MathHelper.sin(stride) * amount * .045f;
        if (inWater) {
            body.pivotY += 1.2f;
            leftFront.pitch = .6f + MathHelper.sin(age * .23f) * .35f;
            rightFront.pitch = .6f + MathHelper.sin(age * .23f + MathHelper.PI) * .35f;
            leftBack.pitch = .7f + MathHelper.sin(age * .23f + MathHelper.PI) * .4f;
            rightBack.pitch = .7f + MathHelper.sin(age * .23f) * .4f;
            tail.yaw = MathHelper.sin(age * .16f) * .18f;
            head.pitch -= .09f;
        }
        int a = activity;
        if (a == BeaverEntity.GNAWING || a == BeaverEntity.BUILDING) {
            body.pitch = -.32f;
            head.pitch = .25f + MathHelper.sin(age * .75f) * .12f;
            leftFront.pitch = rightFront.pitch = -.85f + MathHelper.sin(age * .75f) * .15f;
            leftFront.roll = -.25f;
            rightFront.roll = .25f;
            tail.pitch = .16f;
        }
        if (a == BeaverEntity.GROOMING) {
            head.pitch = .4f;
            head.yaw = MathHelper.sin(age * .12f) * .35f;
            leftFront.pitch = -.9f + MathHelper.sin(age * .5f) * .25f;
        }
        if (a == BeaverEntity.RESTING) {
            body.pivotY += 1.6f;
            head.pitch = .35f;
            head.pivotZ += 1;
            tail.yaw = .5f;
            leftFront.pitch = rightFront.pitch = -.7f;
            leftBack.pitch = rightBack.pitch = -.7f;
        }
        if (a == BeaverEntity.TAIL_SLAP || a == BeaverEntity.FLEEING) {
            tail.pitch = MathHelper.sin(age * .6f) * .4f;
        }
        if (timberLoad == 1 && a == BeaverEntity.HAULING) {
            // A firm jaw grip and small shoulder bob distinguish the return journey.
            head.yaw = MathHelper.clamp(yaw, -15, 15) * MathHelper.RADIANS_PER_DEGREE;
            head.pitch = -.04f + MathHelper.cos(stride) * amount * .055f;
            if (!inWater) body.pivotY -= Math.abs(MathHelper.sin(stride)) * amount * .18f;
        }
        if (timberLoad == 2) {
            // Turn the muzzle toward the timber, keeping the long shaft outside the body.
            head.yaw = -.36f + MathHelper.sin(age * .09f) * .025f;
            head.pitch = .07f + MathHelper.cos(stride) * amount * .035f;
            if (!inWater) {
                body.pitch = .035f;
                body.roll = MathHelper.sin(stride) * amount * .07f;
                leftFront.pitch = rightBack.pitch = MathHelper.cos(stride) * amount * .8f;
                rightFront.pitch = leftBack.pitch = MathHelper.cos(stride + MathHelper.PI) * amount * .8f;
                tail.yaw = -.08f + MathHelper.sin(stride) * amount * .08f;
            }
        }
        if (a == BeaverEntity.CARRYING_FOOD) {
            head.yaw = MathHelper.clamp(yaw, -15, 15) * MathHelper.RADIANS_PER_DEGREE;
            head.pitch = .03f + MathHelper.cos(stride) * amount * .035f;
        }
        if (a == BeaverEntity.EATING) {
            float nibble = MathHelper.sin(age * 1.08f), chew = MathHelper.sin(age * 2.16f);
            body.pitch = -.96f;
            body.pivotY = -9;
            body.pivotZ = 1;
            body.roll = 0;
            head.yaw = MathHelper.sin(age * .09f) * .055f;
            head.pitch = .87f + nibble * .055f;
            head.pivotY += chew * .09f;
            tail.pitch = .96f;
            tail.yaw = .08f;
            leftBack.pitch = rightBack.pitch = .96f;
            leftBack.roll = -.18f;
            rightBack.roll = .18f;
            leftFront.pitch = rightFront.pitch = -1.08f + nibble * .045f;
            leftFront.roll = .57f;
            rightFront.roll = -.57f;
            leftFront.pivotX = 3.2f;
            rightFront.pivotX = -3.2f;
            leftFront.pivotY = rightFront.pivotY = 2.7f + nibble * .09f;
        }
        if (a == BeaverEntity.SLEEPING) {
            float breath = MathHelper.sin(age * .063f);
            body.pivotY = -5.3f - breath * .12f;
            body.pitch = .035f;
            body.roll = -.12f;
            body.yScale = 1 + breath * .025f;
            body.xScale = 1 + breath * .012f;
            head.pitch = .42f;
            head.yaw = -.2f;
            head.pivotZ += 1.1f;
            head.pivotY += .35f;
            leftFront.pitch = rightFront.pitch = -1.35f;
            leftBack.pitch = rightBack.pitch = -1.35f;
            leftFront.pivotY = rightFront.pivotY = leftBack.pivotY = rightBack.pivotY = 2;
            leftFront.roll = .15f;
            rightFront.roll = -.15f;
            tail.yaw = .6f;
            tail.pitch = .04f;
            sleepLids.visible = true;
        }
        if (a == BeaverEntity.DEPOSITING) {
            head.pitch = .26f + MathHelper.sin(age * .32f) * .07f;
            if (!inWater) {
                body.pitch = .04f;
                leftFront.pitch = rightFront.pitch = -.18f;
            }
        }
    }
    /** Both front paws meet at this body-relative grip during the upright meal. */
    public void applyFoodTransform(MatrixStack matrices, boolean eating, float age) {
        if (!eating) {
            applyMouthTransform(matrices);
            return;
        }
        root.rotate(matrices);
        modelRoot.rotate(matrices);
        body.rotate(matrices);
        matrices.translate(0, (4.3 + MathHelper.sin(age * 1.08f) * .09) / 16.0, -8.8 / 16.0);
    }
    /** Head-following grip for the ordinary, proportionally scaled timber load. */
    public void applyMouthTransform(MatrixStack matrices) {
        root.rotate(matrices);
        modelRoot.rotate(matrices);
        body.rotate(matrices);
        head.rotate(matrices);
        matrices.translate(0, 2.4 / 16.0, -6.6 / 16.0);
    }
    /**
     * The full log keeps its source dimensions and its trailing end near the feet.
     * The grip follows the real animated muzzle, while the shaft stays in the
     * beaver's heading frame so looking or paddling cannot swing it through the chest.
     */
    public void applyDraggedTimberTransform(MatrixStack matrices, float age, boolean inWater) {
        MatrixStack jaw = new MatrixStack();
        body.rotate(jaw);
        head.rotate(jaw);
        Vector3f grip = jaw.peek().getPositionMatrix().transformPosition(0, 2.4f / 16, -6.6f / 16, new Vector3f());
        root.rotate(matrices);
        modelRoot.rotate(matrices);
        matrices.translate(grip.x, grip.y, grip.z);
        matrices.scale(1 / MODEL_SCALE, 1 / MODEL_SCALE, 1 / MODEL_SCALE);
        // The muzzle moves inward while unloading; widen the angle just enough
        // to keep the shaft outside the chest throughout that animation.
        float toChest = Math.max(.12f, -.35f - grip.z * MODEL_SCALE);
        float clearanceAngle = (float) Math.toDegrees(Math.atan2(.43f - Math.abs(grip.x) * MODEL_SCALE, toChest));
        float sideways = Math.max(clearanceAngle, 50 + MathHelper.sin(age * .09f) * 1.5f);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(sideways));
        // Y points down in entity model space; put the bottom rear edge on Y=0.
        float drop = inWater ? 0 : -grip.y * MODEL_SCALE - BeaverTimberModel.THICKNESS / 2;
        float pitch = -(float) Math.asin(MathHelper.clamp(drop / BeaverTimberModel.LENGTH, -.3f, .3f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotation(pitch));
    }
}
