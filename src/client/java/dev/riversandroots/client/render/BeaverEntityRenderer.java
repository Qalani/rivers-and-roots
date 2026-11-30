package dev.riversandroots.client.render;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.client.RiversAndRootsClient;
import dev.riversandroots.client.model.BeaverEntityModel;
import dev.riversandroots.client.model.BeaverTimberModel;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

public final class BeaverEntityRenderer extends MobEntityRenderer<BeaverEntity, BeaverEntityModel> {
    private static final Identifier TEXTURE = RiversAndRoots.id("textures/entity/beaver.png");

    public BeaverEntityRenderer(EntityRendererFactory.Context context) {
        super(context, new BeaverEntityModel(context.getPart(RiversAndRootsClient.BEAVER_LAYER)), .4f);
        addFeature(new BeaverTimberFeatureRenderer(this));
        addFeature(new BeaverFoodFeatureRenderer(this, context.getItemRenderer()));
    }

    @Override
    public void render(
            BeaverEntity beaver,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light) {
        super.render(beaver, yaw, tickDelta, matrices, consumers, light);
        if (!beaver.isMealSleeping() || beaver.isInvisible() || dispatcher.getSquaredDistanceToCamera(beaver) > 24 * 24)
            return;
        float age = beaver.age + tickDelta;
        for (int i = 0; i < 3; i++) {
            float progress = ((age + i * 28 + beaver.getId() * 7) % 100) / 100f;
            int alpha = (int) (Math.min(1, Math.min(progress / .15f, (1 - progress) / .22f)) * 205);
            if (alpha < 8) continue;
            matrices.push();
            matrices.translate(.14 + MathHelper.sin(progress * 4 + i) * .07, .6 + progress * .8, 0);
            matrices.multiply(dispatcher.getRotation());
            float scale = .012f + progress * .008f;
            matrices.scale(scale, -scale, scale);
            getTextRenderer()
                    .draw(
                            i == 0 ? "Z" : "z",
                            -2,
                            0,
                            (alpha << 24) | 0xDAF2EC,
                            false,
                            matrices.peek().getPositionMatrix(),
                            consumers,
                            TextRenderer.TextLayerType.NORMAL,
                            0,
                            light);
            matrices.pop();
        }
    }

    @Override
    public Identifier getTexture(BeaverEntity beaver) {
        return TEXTURE;
    }

    @Override
    protected void scale(BeaverEntity entity, MatrixStack matrices, float amount) {
        if (entity.isBaby()) matrices.scale(.55f, .55f, .55f);
    }

    @Override
    public boolean shouldRender(BeaverEntity entity, Frustum frustum, double x, double y, double z) {
        return super.shouldRender(entity, frustum, x, y, z)
                || entity.draggingTimber()
                        && entity.shouldRender(x, y, z)
                        && frustum.isVisible(entity.getBoundingBox().expand(BeaverTimberModel.LENGTH));
    }
}
