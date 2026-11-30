package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryModels;
import dev.riversandroots.fishery.SustainableFisheryBlock;
import dev.riversandroots.fishery.SustainableFisheryBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;

/** Only the building flywheel is a block-entity effect; every skiff and dockhand has its own renderer. */
public final class SustainableFisheryRenderer implements BlockEntityRenderer<SustainableFisheryBlockEntity> {
    private final net.minecraft.client.render.block.BlockRenderManager blocks;

    public SustainableFisheryRenderer(BlockEntityRendererFactory.Context context) {
        blocks = context.getRenderManager();
    }

    @Override
    public void render(
            SustainableFisheryBlockEntity fishery,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        if (fishery.getWorld() == null) return;
        float ticks = fishery.interpolatedTripTicks(tickDelta);
        Direction facing = fishery.getCachedState().get(SustainableFisheryBlock.FACING);
        matrices.push();
        matrices.translate(.5, 0, .5);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(
                switch (facing) {
                    case EAST -> -90;
                    case SOUTH -> 180;
                    case WEST -> 90;
                    default -> 0;
                }));
        // Side flywheel remains physically attached to the station, including while idle.
        matrices.push();
        matrices.translate(.55, .61, 0);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(fishery.active() ? ticks * 7 : 0));
        // The separate hub clears the core axle by .05 model pixels at every wheel angle.
        matrices.scale(.75F, .75F, .75F);
        model(FisheryModels.WHEEL, fishery, matrices, consumers, light, overlay);
        matrices.pop();
        matrices.pop();
    }

    private void model(
            Identifier id,
            SustainableFisheryBlockEntity fishery,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        var model = MinecraftClient.getInstance().getBakedModelManager().getModel(id);
        blocks.getModelRenderer()
                .render(
                        matrices.peek(),
                        consumers.getBuffer(RenderLayer.getSolid()),
                        fishery.getCachedState(),
                        model,
                        1,
                        1,
                        1,
                        light,
                        overlay);
    }

    @Override
    public boolean rendersOutsideBoundingBox(SustainableFisheryBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getRenderDistance() {
        return 64;
    }
}
