package dev.riversandroots.client.render;

import dev.riversandroots.animation.HeronAnimation;
import dev.riversandroots.client.model.HeronEntityModel;
import dev.riversandroots.entity.HeronEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/** A cosmetic catch. It is a rendered vanilla item, never an item entity or inventory reward. */
public final class HeronFishFeatureRenderer extends FeatureRenderer<HeronEntity, HeronEntityModel> {
    private static final ItemStack FISH = new ItemStack(Items.SALMON);
    private final ItemRenderer itemRenderer;

    public HeronFishFeatureRenderer(
            FeatureRendererContext<HeronEntity, HeronEntityModel> context, ItemRenderer itemRenderer) {
        super(context);
        this.itemRenderer = itemRenderer;
    }

    @Override
    public void render(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            HeronEntity entity,
            float limbAngle,
            float limbDistance,
            float tickDelta,
            float animationProgress,
            float headYaw,
            float headPitch) {
        if (!entity.isHoldingFish() || entity.isInvisible()) return;
        matrices.push();
        getContextModel().applyBeakTransform(matrices);
        float scale = .42F;
        if (entity.getFishingPhase() == HeronAnimation.RECOVERING && !entity.isCarryingFishToNest()) {
            float progress = MathHelper.clamp(entity.getPhaseTicks(tickDelta) / HeronAnimation.RECOVERY_TICKS, 0, 1);
            float toss = MathHelper.clamp((progress - .35F) / .40F, 0, 1);
            matrices.translate(0, -Math.sin(toss * Math.PI) * .11, 0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) Math.sin(toss * Math.PI) * 40));
            // Complete the swallow before the server clears the held catch at
            // recovery tick 21. The fish moves toward the throat as it shrinks.
            float swallow = MathHelper.clamp((progress - .70F) / .14F, 0, 1);
            matrices.translate(0, 0, swallow * .13F);
            scale *= 1.0F - swallow;
        } else if (entity.getFishingPhase() == HeronAnimation.FEEDING) {
            float progress = MathHelper.clamp(entity.getPhaseTicks(tickDelta) / HeronAnimation.FEED_TICKS, 0, 1);
            float pass = MathHelper.clamp((progress - .40F) / .10F, 0, 1);
            matrices.translate(0, pass * .06F, 0);
            scale *= 1.0F - pass;
        }
        if (scale <= .001F) {
            matrices.pop();
            return;
        }
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(90));
        matrices.scale(scale, scale, scale);
        itemRenderer.renderItem(
                entity,
                FISH,
                ModelTransformationMode.FIXED,
                false,
                matrices,
                consumers,
                entity.getWorld(),
                light,
                OverlayTexture.DEFAULT_UV,
                entity.getId());
        matrices.pop();
    }
}
