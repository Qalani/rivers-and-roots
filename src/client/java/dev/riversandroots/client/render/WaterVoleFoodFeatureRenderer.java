package dev.riversandroots.client.render;

import dev.riversandroots.client.model.WaterVoleEntityModel;
import dev.riversandroots.vole.WaterVoleEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/** The synced mouthful is the same object shown between the forepaws when the vole sits down. */
public final class WaterVoleFoodFeatureRenderer extends FeatureRenderer<WaterVoleEntity, WaterVoleEntityModel> {
    private final ItemRenderer items;

    public WaterVoleFoodFeatureRenderer(
            FeatureRendererContext<WaterVoleEntity, WaterVoleEntityModel> context, ItemRenderer items) {
        super(context);
        this.items = items;
    }

    @Override
    public void render(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            WaterVoleEntity vole,
            float limbAngle,
            float limbDistance,
            float delta,
            float age,
            float yaw,
            float pitch) {
        if (vole.isInvisible() || vole.carriedFood().isEmpty()) return;
        boolean nibbling = vole.activity() == WaterVoleEntity.NIBBLING;
        matrices.push();
        getContextModel().applyFoodTransform(matrices, nibbling, age);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(
                80 - 35 * getContextModel().sittingProgress()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(18));
        matrices.scale(.19F, .19F, .19F);
        items.renderItem(
                vole,
                vole.carriedFood(),
                ModelTransformationMode.FIXED,
                false,
                matrices,
                consumers,
                vole.getWorld(),
                light,
                OverlayTexture.DEFAULT_UV,
                vole.getId());
        matrices.pop();
    }
}
