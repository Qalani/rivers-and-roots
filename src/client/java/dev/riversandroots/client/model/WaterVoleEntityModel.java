package dev.riversandroots.client.model;

import dev.riversandroots.vole.WaterVoleAnimation;
import dev.riversandroots.vole.WaterVoleEntity;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.SinglePartEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector4f;

/** Original small, blunt-muzzled vole. Every transform is evaluated per frame, not on the AI schedule. */
public final class WaterVoleEntityModel extends SinglePartEntityModel<WaterVoleEntity> {
    public static final float MODEL_SCALE = .82F;
    private final ModelPart root,
            modelRoot,
            body,
            head,
            nose,
            tail,
            tailTip,
            leftFront,
            rightFront,
            leftBack,
            rightBack;
    private final ModelPart leftEar, rightEar, whiskers;
    private float sittingProgress;

    public WaterVoleEntityModel(ModelPart root) {
        this.root = root;
        modelRoot = root.getChild("voleRoot");
        body = modelRoot.getChild("body");
        head = body.getChild("head");
        nose = head.getChild("nose");
        leftEar = head.getChild("leftEar");
        rightEar = head.getChild("rightEar");
        whiskers = head.getChild("whiskers");
        tail = body.getChild("tail");
        tailTip = tail.getChild("tip");
        leftFront = body.getChild("leftFront");
        rightFront = body.getChild("rightFront");
        leftBack = body.getChild("leftBack");
        rightBack = body.getChild("rightBack");
    }

    public static TexturedModelData getTexturedModelData() {
        ModelData data = new ModelData();
        ModelPartData root = data.getRoot();
        ModelPartData base = root.addChild("voleRoot", ModelPartBuilder.create(), ModelTransform.pivot(0, 24, 0));
        ModelPartData body = base.addChild(
                "body",
                ModelPartBuilder.create()
                        .uv(0, 0)
                        .cuboid(-3, -2.5F, -4, 6, 5, 8)
                        .uv(0, 32)
                        .cuboid(-2.5F, -1.9F, 2.8F, 5, 4, 2),
                ModelTransform.pivot(0, -3.6F, 0));
        ModelPartData head = body.addChild(
                "head",
                ModelPartBuilder.create()
                        .uv(32, 0)
                        .cuboid(-2.5F, -2.1F, -3.4F, 5, 4, 5)
                        .uv(32, 12)
                        .cuboid(-1.8F, -.1F, -4.7F, 3.6F, 2.1F, 2)
                        .uv(48, 20)
                        .cuboid(2.43F, -.8F, -2.85F, .18F, 1.0F, 1.1F)
                        .uv(48, 20)
                        .cuboid(-2.61F, -.8F, -2.85F, .18F, 1.0F, 1.1F)
                        .uv(56, 20)
                        .cuboid(2.62F, -.75F, -2.65F, .035F, .30F, .30F)
                        .uv(56, 20)
                        .cuboid(-2.655F, -.75F, -2.65F, .035F, .30F, .30F),
                ModelTransform.pivot(0, -.30F, -3.25F));
        head.addChild(
                "nose",
                ModelPartBuilder.create().uv(48, 20).cuboid(-.6F, -.35F, -.35F, 1.2F, .75F, .7F),
                ModelTransform.pivot(0, .45F, -4.65F));
        // Squared-off soft ears use two tiers to read rounded at this scale.
        head.addChild(
                "leftEar",
                ModelPartBuilder.create()
                        .uv(48, 12)
                        .cuboid(-.85F, -1.65F, -.5F, 1.7F, 1.65F, 1)
                        .uv(48, 12)
                        .cuboid(-.55F, -2.05F, -.38F, 1.1F, .45F, .8F),
                ModelTransform.pivot(1.85F, -1.65F, .15F));
        head.addChild(
                "rightEar",
                ModelPartBuilder.create()
                        .uv(48, 12)
                        .cuboid(-.85F, -1.65F, -.5F, 1.7F, 1.65F, 1)
                        .uv(48, 12)
                        .cuboid(-.55F, -2.05F, -.38F, 1.1F, .45F, .8F),
                ModelTransform.pivot(-1.85F, -1.65F, .15F));
        head.addChild(
                "whiskers",
                ModelPartBuilder.create()
                        .uv(48, 28)
                        .cuboid(1.4F, .35F, -4.28F, 2.2F, .12F, .12F)
                        .uv(48, 28)
                        .cuboid(-3.6F, .35F, -4.28F, 2.2F, .12F, .12F)
                        .uv(48, 28)
                        .cuboid(1.45F, .9F, -4.03F, 2.0F, .12F, .12F)
                        .uv(48, 28)
                        .cuboid(-3.45F, .9F, -4.03F, 2.0F, .12F, .12F),
                ModelTransform.NONE);
        ModelPartData tail = body.addChild(
                "tail",
                ModelPartBuilder.create().uv(20, 20).cuboid(-.7F, -.4F, 0, 1.4F, 1.1F, 4.3F),
                ModelTransform.pivot(0, 1.25F, 3.5F));
        tail.addChild(
                "tip",
                ModelPartBuilder.create().uv(20, 28).cuboid(-.43F, -.25F, 0, .86F, .75F, 2.9F),
                ModelTransform.pivot(0, .10F, 4.15F));
        for (int side : new int[] {-1, 1}) {
            body.addChild(
                    side < 0 ? "rightFront" : "leftFront",
                    ModelPartBuilder.create()
                            .uv(0, 18)
                            .cuboid(-.65F, 0, -.7F, 1.3F, 1.8F, 1.4F)
                            .uv(8, 18)
                            .cuboid(-.7F, 1.5F, -1.3F, 1.4F, .65F, 2),
                    ModelTransform.pivot(side * 2.05F, 1.35F, -2.7F));
            body.addChild(
                    side < 0 ? "rightBack" : "leftBack",
                    ModelPartBuilder.create()
                            .uv(0, 18)
                            .cuboid(-.85F, 0, -.9F, 1.7F, 1.7F, 1.8F)
                            .uv(8, 18)
                            .cuboid(-.85F, 1.35F, -1.5F, 1.7F, .8F, 2.4F),
                    ModelTransform.pivot(side * 2.1F, 1.35F, 2.5F));
        }
        return TexturedModelData.of(data, 64, 64);
    }

    @Override
    public ModelPart getPart() {
        return root;
    }

    @Override
    public void setAngles(
            WaterVoleEntity vole, float limbAngle, float limbDistance, float age, float yaw, float pitch) {
        float delta = Math.clamp(age - vole.age, 0, 1);
        setPose(
                vole.activity(),
                vole.previousActivity(),
                vole.activityTicks(delta),
                vole.isVoleSwimming(),
                limbAngle,
                limbDistance,
                age,
                yaw,
                pitch);
    }

    /** Native client validation calls this same pose path without inventing a separate preview model. */
    public void setPose(
            int activity,
            float stateAge,
            boolean inWater,
            float limbAngle,
            float limbDistance,
            float age,
            float yaw,
            float pitch) {
        setPose(activity, activity, stateAge, inWater, limbAngle, limbDistance, age, yaw, pitch);
    }

    public void setPose(
            int activity,
            int previous,
            float stateAge,
            boolean inWater,
            float limbAngle,
            float limbDistance,
            float age,
            float yaw,
            float pitch) {
        root.traverse().forEach(ModelPart::resetTransform);
        modelRoot.xScale = modelRoot.yScale = modelRoot.zScale = MODEL_SCALE;
        float t = Float.isFinite(age) ? age : 0;
        float a = Float.isFinite(limbAngle) ? limbAngle : 0;
        float distance = Float.isFinite(limbDistance) ? Math.clamp(limbDistance, 0, 1) : 0;
        var weights = WaterVoleAnimation.weights(activity, previous, stateAge);
        float stride = a * 2.6F, amount = Math.min(.68F, distance * 1.8F);
        float sit = weights.sitting(), peek = weights.peeking(), hide = weights.hiding();
        sittingProgress = sit;
        float breath = MathHelper.sin(t * .085F);
        head.yaw = clampFinite(yaw, -38, 38) * MathHelper.RADIANS_PER_DEGREE;
        head.pitch = clampFinite(pitch, -25, 25) * MathHelper.RADIANS_PER_DEGREE;
        leftFront.pitch = rightBack.pitch = MathHelper.cos(stride) * amount;
        rightFront.pitch = leftBack.pitch = MathHelper.cos(stride + MathHelper.PI) * amount;
        body.pivotY -= Math.abs(MathHelper.sin(stride)) * amount * .20F;
        body.roll = MathHelper.sin(stride) * amount * .055F;
        body.yScale = 1 + breath * .012F * (1 - distance);
        tail.yaw = MathHelper.sin(t * .07F) * .12F + MathHelper.sin(stride) * amount * .12F;
        tailTip.yaw = MathHelper.sin(t * .07F - .65F) * .14F;
        nose.zScale = 1 + MathHelper.sin(t * .38F) * .045F;
        whiskers.roll = MathHelper.sin(t * .38F) * .018F;
        leftEar.roll = MathHelper.sin(t * .105F) * .045F;
        rightEar.roll = -MathHelper.sin(t * .105F + 1) * .045F;
        if (inWater) {
            body.pivotY += .6F;
            body.pitch = .04F;
            head.pitch -= .12F;
            leftFront.pitch = .55F + MathHelper.sin(t * .48F) * .55F;
            rightFront.pitch = .55F + MathHelper.sin(t * .48F + MathHelper.PI) * .55F;
            leftBack.pitch = .85F + MathHelper.sin(t * .48F + MathHelper.PI) * .40F;
            rightBack.pitch = .85F + MathHelper.sin(t * .48F) * .40F;
            tail.yaw = MathHelper.sin(t * .18F) * .22F;
            tailTip.yaw = MathHelper.sin(t * .18F - .7F) * .20F;
        }
        if (activity == WaterVoleEntity.CARRYING) {
            head.yaw *= .4F;
            head.pitch = .04F + MathHelper.sin(stride) * amount * .025F;
        }
        if (sit > 0) {
            float nibble = MathHelper.sin(t * 1.45F);
            body.pitch = mix(body.pitch, -.78F, sit);
            body.pivotY = mix(body.pivotY, -4.6F, sit);
            body.pivotZ = .75F * sit;
            body.roll *= 1 - sit;
            head.pitch = mix(head.pitch, .69F + nibble * .045F, sit);
            head.yaw = mix(head.yaw, MathHelper.sin(t * .08F) * .08F, sit);
            head.pivotY += MathHelper.sin(t * 2.9F) * .045F * sit;
            leftFront.pitch = mix(leftFront.pitch, -.50F + nibble * .035F, sit);
            rightFront.pitch = mix(rightFront.pitch, -.50F + nibble * .035F, sit);
            leftFront.roll = .48F * sit;
            rightFront.roll = -.48F * sit;
            leftFront.pivotX = mix(leftFront.pivotX, 1.50F, sit);
            rightFront.pivotX = mix(rightFront.pivotX, -1.50F, sit);
            leftFront.pivotY = mix(leftFront.pivotY, 2.30F, sit);
            rightFront.pivotY = mix(rightFront.pivotY, 2.30F, sit);
            leftFront.pivotZ = mix(leftFront.pivotZ, -4.05F, sit);
            rightFront.pivotZ = mix(rightFront.pivotZ, -4.05F, sit);
            leftBack.pitch = mix(leftBack.pitch, .78F, sit);
            rightBack.pitch = mix(rightBack.pitch, .78F, sit);
            tail.pitch = .78F * sit;
        }
        if (peek > 0) {
            body.pitch = mix(body.pitch, -.16F, peek);
            body.pivotY -= peek * .55F;
            head.pitch = mix(head.pitch, -.05F, peek);
            head.yaw = mix(head.yaw, MathHelper.sin(t * .075F) * .32F, peek);
            leftFront.pitch = mix(leftFront.pitch, -.20F, peek);
            rightFront.pitch = mix(rightFront.pitch, -.20F, peek);
            leftEar.roll -= .12F * peek;
            rightEar.roll += .12F * peek;
        }
        if (hide > 0) {
            body.pivotY += 1.15F * hide;
            body.yScale *= 1 - .12F * hide;
            head.pitch = mix(head.pitch, .15F, hide);
            head.pivotZ += .45F * hide;
            leftFront.pitch = mix(leftFront.pitch, -.8F, hide);
            rightFront.pitch = mix(rightFront.pitch, -.8F, hide);
            leftBack.pitch = mix(leftBack.pitch, -.8F, hide);
            rightBack.pitch = mix(rightBack.pitch, -.8F, hide);
            tail.yaw = mix(tail.yaw, .48F, hide);
        }
    }

    public void applyFoodTransform(MatrixStack matrices, boolean nibbling, float age) {
        root.rotate(matrices);
        modelRoot.rotate(matrices);
        body.rotate(matrices);
        MatrixStack local = new MatrixStack();
        head.rotate(local);
        Vector4f mouth =
                new Vector4f(0, .92F / 16, -4.96F / 16, 1).mul(local.peek().getPositionMatrix());
        float pawY = (3.55F + MathHelper.sin(age * 1.45F) * .03F) / 16;
        matrices.translate(
                mix(mouth.x, 0, sittingProgress),
                mix(mouth.y, pawY, sittingProgress),
                mix(mouth.z, -6.0F / 16, sittingProgress));
    }

    public float sittingProgress() {
        return sittingProgress;
    }

    private static float smooth(float from, float to, float value) {
        float n = clampFinite((value - from) / (to - from), 0, 1);
        return n * n * (3 - 2 * n);
    }

    private static float clampFinite(float value, float min, float max) {
        return Float.isFinite(value) ? Math.clamp(value, min, max) : min;
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
