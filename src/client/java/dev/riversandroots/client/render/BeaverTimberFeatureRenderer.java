package dev.riversandroots.client.render;

import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.client.model.BeaverEntityModel;
import dev.riversandroots.client.model.BeaverTimberModel;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/** A server-synchronised timber load; no inventory item or client-only pickup is created. */
public final class BeaverTimberFeatureRenderer extends FeatureRenderer<BeaverEntity, BeaverEntityModel> {
    public BeaverTimberFeatureRenderer(FeatureRendererContext<BeaverEntity, BeaverEntityModel> context) {
        super(context);
    }

    @Override
    public void render(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            BeaverEntity entity,
            float limbAngle,
            float limbDistance,
            float tickDelta,
            float age,
            float headYaw,
            float headPitch) {
        if (entity.isInvisible() || entity.timberLoad() == 0 && !entity.carryingBranch()) return;
        matrices.push();
        applyLoadTransform(matrices, getContextModel(), entity.timberLoad(), age, entity.isTouchingWater());
        BeaverTimberModel.render(
                matrices,
                consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(BeaverTimberModel.TEXTURE)),
                light,
                LivingEntityRenderer.getOverlay(entity, 0));
        matrices.pop();
    }
    /** Shared by the live feature and the headless client geometry/animation probe. */
    public static void applyLoadTransform(
            MatrixStack matrices, BeaverEntityModel model, int load, float age, boolean inWater) {
        if (load == 2) {
            model.applyDraggedTimberTransform(matrices, age, inWater);
        } else {
            model.applyMouthTransform(matrices);
            float scale = BeaverTimberModel.BRANCH_SCALE / BeaverEntityModel.MODEL_SCALE;
            matrices.scale(scale, scale, scale);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(90));
            matrices.translate(0, 0, -BeaverTimberModel.LENGTH / 2);
        }
    }
}
