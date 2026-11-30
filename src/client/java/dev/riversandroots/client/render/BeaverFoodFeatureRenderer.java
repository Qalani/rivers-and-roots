package dev.riversandroots.client.render;

import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.client.model.BeaverEntityModel;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/** The real synced mouthful transfers into the two-paw grip for the eating pose. */
public final class BeaverFoodFeatureRenderer extends FeatureRenderer<BeaverEntity, BeaverEntityModel> {
    private final ItemRenderer items;

    public BeaverFoodFeatureRenderer(
            FeatureRendererContext<BeaverEntity, BeaverEntityModel> context, ItemRenderer items) {
        super(context);
        this.items = items;
    }

    @Override
    public void render(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            BeaverEntity beaver,
            float limbAngle,
            float limbDistance,
            float tickDelta,
            float age,
            float yaw,
            float pitch) {
        if (beaver.isInvisible() || beaver.mealFood().isEmpty() || beaver.haulingTimber()) return;
        matrices.push();
        getContextModel().applyFoodTransform(matrices, beaver.isEating(), age);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(beaver.isEating() ? -35 : 90));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(20));
        matrices.scale(.42f, .42f, .42f);
        items.renderItem(
                beaver,
                beaver.mealFood(),
                ModelTransformationMode.FIXED,
                false,
                matrices,
                consumers,
                beaver.getWorld(),
                light,
                OverlayTexture.DEFAULT_UV,
                beaver.getId());
        matrices.pop();
    }
}
