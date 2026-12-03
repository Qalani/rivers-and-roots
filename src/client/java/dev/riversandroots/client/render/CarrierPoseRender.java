package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryDockhandModels;
import dev.riversandroots.client.model.FisheryModels;
import dev.riversandroots.fishery.CarrierPose;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * The twelve ways a Carrier's Hut Cogling carries its load. Everything here is in the Cogling's own body space,
 * where one unit is a block of the unscaled model and the front is -Z; positions below are written in model
 * pixels. Arms either swing free at a pitch and roll, or reach for an exact hand point.
 */
final class CarrierPoseRender {
    private static final double PX = 1 / 16.0, ARM = .225;

    /** One arm: a free swing, or an exact hand point to reach for. */
    record Arm(float pitch, float roll, @Nullable Vec3d hand) {
        static Arm free(float pitch, float roll) {
            return new Arm(pitch, roll, null);
        }

        static Arm reach(double x, double y, double z) {
            return new Arm(0, 0, new Vec3d(x * PX, y * PX, z * PX));
        }
    }

    record Frame(float bodyPitch, float bodyRoll, float headYaw, float headPitch, Arm left, Arm right) {}

    private CarrierPoseRender() {}

    static Vec3d shoulder(int side) {
        return new Vec3d(side * 3.35 * PX, 7.4 * PX, 0);
    }

    /** Where a free arm's hand is, matching the arm drawing's own rotation. */
    static Vec3d hand(int side, Arm arm) {
        if (arm.hand() != null) return arm.hand();
        double p = Math.toRadians(arm.pitch()), r = Math.toRadians(arm.roll());
        return shoulder(side)
                .add(ARM * Math.cos(p) * Math.sin(r), -ARM * Math.cos(p) * Math.cos(r), -ARM * Math.sin(p));
    }

    static Frame frame(CarrierPose pose, float age, float step) {
        Arm swingLeft = Arm.free(-step * 25, -8), swingRight = Arm.free(step * 25, 8);
        float wobble = MathHelper.sin(age * .22F);
        return switch (pose) {
            case CHEST_CRATE -> new Frame(-5, 0, 0, 0, Arm.reach(-2.7, 6.0, -3.6), Arm.reach(2.7, 6.0, -3.6));
            case SHOULDER_SACK -> new Frame(7, -4, -6, 0, swingLeft, Arm.free(168, 14));
            case UNDER_ARM -> new Frame(2, 4, 4, 0, Arm.reach(-4.1, 4.6, -1.4), swingRight);
            case ON_HEAD -> new Frame(
                    0, MathHelper.sin(age * .18F) * 2.5F, 0, -4, Arm.free(172, -22), Arm.free(172, 22));
            case BACK_BASKET -> new Frame(9, 0, 0, -6, Arm.free(28, 16), Arm.free(28, -16));
            case YOKE -> new Frame(4, MathHelper.sin(age * .45F) * 1.5F, 0, 0, Arm.free(170, -30), Arm.free(170, 30));
            case BY_THE_TAIL -> new Frame(-3, -3, 8, -10, swingLeft, Arm.free(158, 12));
            case TOOL_ON_SHOULDER -> new Frame(2, 0, 0, 0, swingLeft, Arm.free(118, 6));
            case TOWER -> new Frame(-6, wobble * 2, 28, 0, Arm.reach(-2.7, 5.8, -3.4), Arm.reach(2.7, 5.8, -3.4));
            case CRADLED -> new Frame(-3, 0, 0, 18, Arm.reach(-1.7, 5.5, -3.1), Arm.reach(1.7, 5.5, -3.1));
            case DRAGGED -> new Frame(16, 2, -10, 8, Arm.free(-step * 40, -10), Arm.free(-48, 10));
            case OVERHEAD -> new Frame(-4, 0, 0, -14, Arm.free(150, -10), Arm.free(150, 10));
        };
    }

    /** Draws the load and any props, in body space, once the body has been placed. */
    static void load(
            CarrierPose pose,
            Frame frame,
            ItemStack stack,
            float age,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay,
            Entity actor) {
        int seed = actor.getId();
        switch (pose) {
            case CHEST_CRATE -> {
                matrices.push();
                at(matrices, 0, 4.9, -4.2);
                matrices.scale(.36F, .36F, .36F);
                FisheryCargoRender.render(stack, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case SHOULDER_SACK -> {
                matrices.push();
                at(matrices, 2.4, 7.4, 1.9);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-28));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(12));
                FisherySocialRender.model(FisheryDockhandModels.SACK, matrices, consumers, light, overlay);
                at(matrices, 0, 6.2, 0);
                item(stack, .2F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case UNDER_ARM -> {
                matrices.push();
                at(matrices, -4.4, 5.6, .2);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-8));
                item(stack, .3F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case ON_HEAD -> {
                matrices.push();
                at(matrices, 0, 16.9, 0);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.sin(age * .18F + 1) * 4));
                item(stack, .34F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case BACK_BASKET -> {
                matrices.push();
                at(matrices, 0, 4.4, 3.4);
                FisherySocialRender.model(FisheryDockhandModels.BASKET, matrices, consumers, light, overlay);
                at(matrices, 0, 5.4, 0);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(15));
                item(stack, .24F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case YOKE -> {
                matrices.push();
                at(matrices, 0, 8.4, .6);
                FisherySocialRender.model(FisheryDockhandModels.YOKE, matrices, consumers, light, overlay);
                for (int side : new int[] {-1, 1}) {
                    matrices.push();
                    at(matrices, side * 7.6, 0, 0);
                    // Baskets swing on their ropes, a half-beat apart.
                    matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(MathHelper.sin(age * .45F + side) * 9));
                    at(matrices, 0, -4.6, 0);
                    FisherySocialRender.model(FisheryDockhandModels.ROPE, matrices, consumers, light, overlay);
                    at(matrices, 0, -4.0, 0);
                    matrices.scale(.8F, .8F, .8F);
                    FisherySocialRender.model(FisheryDockhandModels.BASKET, matrices, consumers, light, overlay);
                    at(matrices, 0, 5.6, 0);
                    item(stack, .2F, matrices, consumers, light, overlay, actor, seed + side);
                    matrices.pop();
                }
                matrices.pop();
            }
            case BY_THE_TAIL -> {
                Vec3d hand = hand(1, frame.right());
                matrices.push();
                matrices.translate(hand.x, hand.y - 2.4 * PX, hand.z - .3 * PX);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(135 + MathHelper.sin(age * .3F) * 6));
                item(stack, .3F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case TOOL_ON_SHOULDER -> {
                Vec3d hand = hand(1, frame.right());
                matrices.push();
                matrices.translate(hand.x, hand.y, hand.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(90));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-15));
                at(matrices, -2.6, 2.2, 0);
                item(stack, .34F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case TOWER -> {
                float wobble = MathHelper.sin(age * .22F);
                matrices.push();
                at(matrices, 0, 4.6, -4.2);
                for (int level = 0; level < 3; level++) {
                    matrices.push();
                    at(matrices, level * wobble * .45, level * 2.95, 0);
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(level * wobble * 3));
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((level - 1) * 7));
                    matrices.scale(.36F, .36F, .36F);
                    if (level == 2) FisheryCargoRender.render(stack, matrices, consumers, light, overlay, actor, seed);
                    else FisherySocialRender.model(FisheryModels.CARGO_CRATE, matrices, consumers, light, overlay);
                    matrices.pop();
                }
                matrices.pop();
            }
            case CRADLED -> {
                matrices.push();
                at(matrices, 0, 5.8, -3.5);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(80));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.sin(age * .1F) * 10));
                item(stack, .26F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case DRAGGED -> {
                matrices.push();
                at(matrices, 2.2, 1.6, 6.4);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-62));
                FisherySocialRender.model(FisheryDockhandModels.SACK, matrices, consumers, light, overlay);
                at(matrices, 0, 6.0, 0);
                item(stack, .18F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
            case OVERHEAD -> {
                matrices.push();
                at(matrices, 0, 13.4, -4.4);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((age * 4) % 360));
                item(stack, .3F, matrices, consumers, light, overlay, actor, seed);
                matrices.pop();
            }
        }
    }

    private static void at(MatrixStack matrices, double x, double y, double z) {
        matrices.translate(x * PX, y * PX, z * PX);
    }

    /** The real stack itself, centred on the current point, without a crate. */
    private static void item(
            ItemStack stack,
            float scale,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay,
            Entity actor,
            int seed) {
        matrices.push();
        matrices.scale(scale, scale, scale);
        MinecraftClient.getInstance()
                .getItemRenderer()
                .renderItem(
                        stack,
                        ModelTransformationMode.FIXED,
                        light,
                        overlay,
                        matrices,
                        consumers,
                        actor.getWorld(),
                        seed);
        matrices.pop();
    }
}
