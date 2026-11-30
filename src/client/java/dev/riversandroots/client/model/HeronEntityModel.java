package dev.riversandroots.client.model;

import dev.riversandroots.animation.HeronAnimation;
import dev.riversandroots.entity.HeronEntity;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.SinglePartEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/**
 * Original mesh and texture: Pavocado / Exotic Birds (All Rights Reserved).
 * Animation rig and Fabric adaptation: Rivers and Roots. See THIRD_PARTY_NOTICES.txt.
 * Generated from the same data as art/heron.bbmodel.
 */
public final class HeronEntityModel extends SinglePartEntityModel<HeronEntity> {
    private final ModelPart root;
    private final ModelPart[] parts;
    private final HeronAnimation.Pose pose = new HeronAnimation.Pose();
    private final Map<HeronEntity, WakeTransition> wakeTransitions = new WeakHashMap<>();

    private static final class WakeTransition {
        final HeronAnimation.Pose previous = new HeronAnimation.Pose();
        final HeronAnimation.Pose from = new HeronAnimation.Pose();
        int phase = -1;
        float startedAt = -1000;
    }

    public HeronEntityModel(ModelPart root) {
        this.root = root;
        this.parts = new ModelPart[] {
            root.getChild("modelRoot"),
            root.getChild("modelRoot").getChild("body"),
            root.getChild("modelRoot").getChild("body").getChild("tail"),
            root.getChild("modelRoot").getChild("body").getChild("leftWing"),
            root.getChild("modelRoot").getChild("body").getChild("rightWing"),
            root.getChild("modelRoot").getChild("body").getChild("lowerNeck"),
            root.getChild("modelRoot").getChild("body").getChild("lowerNeck").getChild("upperNeck"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head"),
            root.getChild("modelRoot").getChild("leftLeg"),
            root.getChild("modelRoot").getChild("rightLeg"),
            root.getChild("modelRoot").getChild("body").getChild("mesh_breast"),
            root.getChild("modelRoot").getChild("body").getChild("mesh_back"),
            root.getChild("modelRoot").getChild("body").getChild("leftWing").getChild("mesh_leftWing"),
            root.getChild("modelRoot").getChild("body").getChild("rightWing").getChild("mesh_rightWing"),
            root.getChild("modelRoot").getChild("body").getChild("mesh_body"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head")
                    .getChild("mesh_headQuiff"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head")
                    .getChild("mesh_upperBeak"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head")
                    .getChild("mesh_lowerBeak"),
            root.getChild("modelRoot").getChild("body").getChild("tail").getChild("mesh_tailLeft"),
            root.getChild("modelRoot").getChild("body").getChild("tail").getChild("mesh_tailRight"),
            root.getChild("modelRoot").getChild("rightLeg").getChild("mesh_rightThigh"),
            root.getChild("modelRoot")
                    .getChild("rightLeg")
                    .getChild("mesh_rightThigh")
                    .getChild("mesh_rightAnkle"),
            root.getChild("modelRoot")
                    .getChild("rightLeg")
                    .getChild("mesh_rightThigh")
                    .getChild("mesh_rightAnkle")
                    .getChild("mesh_rightFoot"),
            root.getChild("modelRoot")
                    .getChild("rightLeg")
                    .getChild("mesh_rightThigh")
                    .getChild("mesh_rightAnkle")
                    .getChild("mesh_rightTalon"),
            root.getChild("modelRoot").getChild("leftLeg").getChild("mesh_leftThigh"),
            root.getChild("modelRoot")
                    .getChild("leftLeg")
                    .getChild("mesh_leftThigh")
                    .getChild("mesh_leftAnkle"),
            root.getChild("modelRoot")
                    .getChild("leftLeg")
                    .getChild("mesh_leftThigh")
                    .getChild("mesh_leftAnkle")
                    .getChild("mesh_leftFoot"),
            root.getChild("modelRoot")
                    .getChild("leftLeg")
                    .getChild("mesh_leftThigh")
                    .getChild("mesh_leftAnkle")
                    .getChild("mesh_leftTalon"),
            root.getChild("modelRoot").getChild("body").getChild("lowerNeck").getChild("mesh_neck"),
            root.getChild("modelRoot").getChild("body").getChild("mesh_feathers"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head")
                    .getChild("mesh_head"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head")
                    .getChild("mesh_head")
                    .getChild("leftEyelid"),
            root.getChild("modelRoot")
                    .getChild("body")
                    .getChild("lowerNeck")
                    .getChild("upperNeck")
                    .getChild("head")
                    .getChild("mesh_head")
                    .getChild("rightEyelid")
        };
    }

    public static TexturedModelData getTexturedModelData() {
        ModelData modelData = new ModelData();
        ModelPartData root = modelData.getRoot();
        ModelPartData modelRoot = root.addChild(
                "modelRoot", ModelPartBuilder.create(), ModelTransform.of(0.0F, 4.48F, 0.0F, 0.0F, 0.0F, 0.0F));
        ModelPartData body = modelRoot.addChild(
                "body", ModelPartBuilder.create(), ModelTransform.of(0.0F, 2.0F, -2.0F, 0.0F, 0.0F, 0.0F));
        ModelPartData tail =
                body.addChild("tail", ModelPartBuilder.create(), ModelTransform.of(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F));
        ModelPartData leftWing = body.addChild(
                "leftWing", ModelPartBuilder.create(), ModelTransform.of(3.0F, 0.0F, -2.0F, 0.0F, 0.0F, 0.0F));
        ModelPartData rightWing = body.addChild(
                "rightWing", ModelPartBuilder.create(), ModelTransform.of(-3.0F, 0.0F, -2.0F, 0.0F, 0.0F, 0.0F));
        ModelPartData lowerNeck = body.addChild(
                "lowerNeck", ModelPartBuilder.create(), ModelTransform.of(0.0F, -1.2F, -1.5F, 0.0F, 0.0F, 0.0F));
        ModelPartData upperNeck = lowerNeck.addChild(
                "upperNeck", ModelPartBuilder.create(), ModelTransform.of(0.0F, -4.8F, -0.5F, 0.0F, 0.0F, 0.0F));
        ModelPartData head = upperNeck.addChild(
                "head", ModelPartBuilder.create(), ModelTransform.of(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F));
        ModelPartData leftLeg = modelRoot.addChild(
                "leftLeg", ModelPartBuilder.create(), ModelTransform.of(1.0F, 7.0F, 0.6F, 0.0F, 0.0F, 0.0F));
        ModelPartData rightLeg = modelRoot.addChild(
                "rightLeg", ModelPartBuilder.create(), ModelTransform.of(-1.0F, 7.0F, 0.6F, 0.0F, 0.0F, 0.0F));
        ModelPartData mesh_breast = body.addChild(
                "mesh_breast",
                ModelPartBuilder.create().uv(0, 13).cuboid(-3.0F, -2.5F, -2.6F, 6.0F, 5.0F, 5.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.0698132F, 0.0F, 0.0F));
        ModelPartData mesh_back = body.addChild(
                "mesh_back",
                ModelPartBuilder.create().uv(0, 0).cuboid(-2.5F, 0.0F, -2.0F, 5.0F, 8.0F, 5.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.7853982F, 0.0F, 0.0F));
        ModelPartData mesh_leftWing = leftWing.addChild(
                "mesh_leftWing",
                ModelPartBuilder.create().uv(31, 0).cuboid(0.0F, -1.0F, -2.0F, 1.0F, 15.0F, 7.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.9075712F, 0.0F, 0.0349066F));
        ModelPartData mesh_rightWing = rightWing.addChild(
                "mesh_rightWing",
                ModelPartBuilder.create().uv(47, 0).cuboid(-1.0F, -1.0F, -2.0F, 1.0F, 15.0F, 7.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.9075712F, 0.0F, -0.0349066F));
        ModelPartData mesh_body = body.addChild(
                "mesh_body",
                ModelPartBuilder.create().uv(0, 31).cuboid(-2.0F, 0.3F, -3.1F, 4.0F, 14.0F, 3.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.837758F, 0.0F, 0.0F));
        ModelPartData mesh_headQuiff = head.addChild(
                "mesh_headQuiff",
                ModelPartBuilder.create().uv(11, 23).cuboid(-1.5F, -3.5F, 1.5F, 3.0F, 2.0F, 3.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, -0.0439947F, 0.0F, 0.0F));
        ModelPartData mesh_upperBeak = head.addChild(
                "mesh_upperBeak",
                ModelPartBuilder.create().uv(16, 23).cuboid(-0.5F, -2.5F, -7.5F, 1.0F, 1.0F, 8.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.2617994F, 0.0F, 0.0F));
        ModelPartData mesh_lowerBeak = head.addChild(
                "mesh_lowerBeak",
                ModelPartBuilder.create().uv(16, 32).cuboid(-1.0F, -1.5F, -8.5F, 2.0F, 1.0F, 8.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.1396263F, 0.0F, 0.0F));
        ModelPartData mesh_tailLeft = tail.addChild(
                "mesh_tailLeft",
                ModelPartBuilder.create().uv(0, 48).cuboid(-0.5F, 6.0F, 0.5F, 3.0F, 5.0F, 4.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.418879F, -0.0546288F, 0.0174533F));
        ModelPartData mesh_tailRight = tail.addChild(
                "mesh_tailRight",
                ModelPartBuilder.create().uv(14, 48).cuboid(-2.5F, 6.0F, 0.5F, 3.0F, 5.0F, 4.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.418879F, 0.0546319F, -0.0174533F));
        ModelPartData mesh_rightThigh = rightLeg.addChild(
                "mesh_rightThigh",
                ModelPartBuilder.create().uv(33, 22).cuboid(-0.5F, 0.0F, -0.5F, 1.0F, 7.0F, 1.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.1570796F, 0.0F, 0.0F));
        ModelPartData mesh_rightAnkle = mesh_rightThigh.addChild(
                "mesh_rightAnkle",
                ModelPartBuilder.create().uv(37, 22).cuboid(-0.5F, -0.2F, -0.5F, 1.0F, 10.0F, 1.0F),
                ModelTransform.of(0.0F, 7.0F, 0.0F, -0.2967059F, 0.0F, 0.0F));
        ModelPartData mesh_rightFoot = mesh_rightAnkle.addChild(
                "mesh_rightFoot",
                ModelPartBuilder.create().uv(51, 22).cuboid(-1.0F, 0.0F, -3.0F, 2.0F, 1.0F, 4.0F),
                ModelTransform.of(0.0F, 9.0F, 0.0F, 0.1745329F, 0.0F, 0.0F));
        ModelPartData mesh_rightTalon = mesh_rightAnkle.addChild(
                "mesh_rightTalon",
                ModelPartBuilder.create().uv(51, 32).cuboid(-0.5F, 0.0F, 0.5F, 1.0F, 1.0F, 2.0F),
                ModelTransform.of(0.0F, 9.0F, 0.5F, -0.0298132F, 0.0F, 0.0F));
        ModelPartData mesh_leftThigh = leftLeg.addChild(
                "mesh_leftThigh",
                ModelPartBuilder.create().uv(42, 22).cuboid(-0.5F, 0.0F, -0.5F, 1.0F, 7.0F, 1.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.1570796F, 0.0F, 0.0F));
        ModelPartData mesh_leftAnkle = mesh_leftThigh.addChild(
                "mesh_leftAnkle",
                ModelPartBuilder.create().uv(46, 22).cuboid(-0.5F, -0.2F, -0.5F, 1.0F, 10.0F, 1.0F),
                ModelTransform.of(0.0F, 7.0F, 0.0F, -0.2967059F, 0.0F, 0.0F));
        ModelPartData mesh_leftFoot = mesh_leftAnkle.addChild(
                "mesh_leftFoot",
                ModelPartBuilder.create().uv(51, 27).cuboid(-1.0F, 0.0F, -3.0F, 2.0F, 1.0F, 4.0F),
                ModelTransform.of(0.0F, 9.0F, 0.0F, 0.1745329F, 0.0F, 0.0F));
        ModelPartData mesh_leftTalon = mesh_leftAnkle.addChild(
                "mesh_leftTalon",
                ModelPartBuilder.create().uv(57, 32).cuboid(-0.5F, 0.0F, 0.5F, 1.0F, 1.0F, 2.0F),
                ModelTransform.of(0.0F, 9.0F, 0.5F, -0.0298132F, 0.0F, 0.0F));
        ModelPartData mesh_neck = lowerNeck.addChild(
                "mesh_neck",
                ModelPartBuilder.create().uv(20, 0).cuboid(-1.0F, -5.0F, -2.0F, 2.0F, 7.0F, 2.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, -0.1858931F, 0.0F, 0.0F));
        ModelPartData mesh_feathers = body.addChild(
                "mesh_feathers",
                ModelPartBuilder.create().uv(40, 32).cuboid(-0.5F, 1.0F, -2.4F, 1.0F, 8.0F, 4.0F),
                ModelTransform.of(0.0F, -1.0F, -1.0F, -0.1115358F, 0.0F, 0.0F));
        ModelPartData mesh_head = head.addChild(
                "mesh_head",
                ModelPartBuilder.create().uv(0, 23).cuboid(-1.5F, -3.0F, -2.5F, 3.0F, 3.0F, 5.0F),
                ModelTransform.of(0.0F, 0.0F, 0.0F, 0.0523599F, 0.0F, 0.0F));
        ModelPartData leftEyelid = mesh_head.addChild(
                "leftEyelid",
                ModelPartBuilder.create().uv(1, 30).cuboid(1.515F, 0.0F, 0.0F, 0.04F, 0.08F, 0.08F),
                ModelTransform.of(0.0F, -2.025F, -2.35F, 0.0F, 0.0F, 0.0F));
        ModelPartData rightEyelid = mesh_head.addChild(
                "rightEyelid",
                ModelPartBuilder.create().uv(1, 30).cuboid(-1.555F, 0.0F, 0.0F, 0.04F, 0.08F, 0.08F),
                ModelTransform.of(0.0F, -2.025F, -2.35F, 0.0F, 0.0F, 0.0F));
        return TexturedModelData.of(modelData, 64, 64);
    }

    @Override
    public ModelPart getPart() {
        return root;
    }

    /** Includes every parent transform so the catch stays in the animated beak. */
    public void applyBeakTransform(MatrixStack matrices) {
        root.rotate(matrices);
        for (int part : new int[] {
            HeronAnimation.MODEL_ROOT,
            HeronAnimation.BODY,
            HeronAnimation.LOWER_NECK,
            HeronAnimation.UPPER_NECK,
            HeronAnimation.HEAD,
            HeronAnimation.MESH_UPPER_BEAK
        }) parts[part].rotate(matrices);
        matrices.translate(0.0, -2.0 / 16.0, -5.5 / 16.0);
    }

    @Override
    public void setAngles(
            HeronEntity entity,
            float limbAngle,
            float limbDistance,
            float animationProgress,
            float headYaw,
            float headPitch) {
        root.traverse().forEach(ModelPart::resetTransform);
        float tickDelta = MathHelper.clamp(animationProgress - entity.age, 0.0F, 1.0F);
        // 24,000 is an exact multiple of the idle period; bounded conversion
        // retains smooth sub-tick motion even after a world has run for months.
        float idleTime = Math.floorMod(entity.getWorld().getTime(), 24000L) + tickDelta;
        HeronAnimation.fill(
                pose,
                entity.getFishingPhase(),
                entity.getPhaseTicks(tickDelta),
                idleTime,
                entity.getVisualSeed(),
                limbAngle,
                limbDistance,
                headYaw * MathHelper.RADIANS_PER_DEGREE,
                headPitch * MathHelper.RADIANS_PER_DEGREE,
                entity.hasRecoveryFromStrike());
        WakeTransition wake = wakeTransitions.computeIfAbsent(entity, ignored -> new WakeTransition());
        int phase = entity.getFishingPhase();
        float age = entity.age + tickDelta;
        if (wake.phase != phase) {
            if (wake.phase >= HeronAnimation.RESTING && wake.phase <= HeronAnimation.SHELTERING) {
                wake.from.copyFrom(wake.previous);
                wake.startedAt = age;
            }
            wake.phase = phase;
        }
        float wakeTicks = phase == HeronAnimation.TAKEOFF ? 3.0F : 8.0F;
        if (age - wake.startedAt < wakeTicks) {
            float blend = MathHelper.clamp((age - wake.startedAt) / wakeTicks, 0.0F, 1.0F);
            pose.blendFrom(wake.from, blend * blend * (3.0F - 2.0F * blend));
        }
        wake.previous.copyFrom(pose);
        for (int i = 0; i < parts.length; i++) {
            ModelPart part = parts[i];
            part.pitch += pose.get(i, HeronAnimation.PITCH);
            part.yaw += pose.get(i, HeronAnimation.YAW);
            part.roll += pose.get(i, HeronAnimation.ROLL);
            part.pivotX += pose.get(i, HeronAnimation.X);
            part.pivotY += pose.get(i, HeronAnimation.Y);
            part.pivotZ += pose.get(i, HeronAnimation.Z);
            part.xScale = pose.get(i, HeronAnimation.SCALE_X);
            part.yScale = pose.get(i, HeronAnimation.SCALE_Y);
            part.zScale = pose.get(i, HeronAnimation.SCALE_Z);
        }
        if (entity.isBaby()) {
            float juvenile = 1.0F - MathHelper.clamp(entity.getChickProgress(), 0.0F, 1.0F);
            parts[HeronAnimation.BODY].xScale *= 1.0F + 0.10F * juvenile;
            parts[HeronAnimation.BODY].zScale *= 1.0F + 0.05F * juvenile;
            parts[HeronAnimation.LOWER_NECK].yScale *= 1.0F - 0.10F * juvenile;
            parts[HeronAnimation.HEAD].xScale *= 1.0F + 0.14F * juvenile;
            parts[HeronAnimation.HEAD].yScale *= 1.0F + 0.10F * juvenile;
            parts[HeronAnimation.HEAD].zScale *= 1.0F + 0.10F * juvenile;
        }
    }
}
