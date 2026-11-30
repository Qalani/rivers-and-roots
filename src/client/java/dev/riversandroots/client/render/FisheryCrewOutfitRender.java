package dev.riversandroots.client.render;

import dev.riversandroots.client.model.FisheryCrewOutfitModels;
import dev.riversandroots.fishery.FisheryContent;
import dev.riversandroots.fishery.FisheryCrewPersonality;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

/** Accessories follow the existing articulated torso/head, including handoffs and tumble reactions. */
final class FisheryCrewOutfitRender {
    private FisheryCrewOutfitRender() {}

    static void body(
            FisheryCrewPersonality personality,
            int variant,
            int color,
            boolean dockhand,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        matrices.push();
        if (dockhand) matrices.translate(0, 4.0 / 16, -.7 / 16);
        model(FisheryCrewOutfitModels.body(personality), color, matrices, consumers, light, overlay);
        matrices.translate((variant % 2 == 0 ? -1.62 : 1.62) / 16, 1.22 / 16, -2.19 / 16);
        model(FisheryCrewOutfitModels.badge(variant), color, matrices, consumers, light, overlay);
        matrices.pop();
    }

    static void head(
            FisheryCrewPersonality personality,
            int color,
            boolean dockhand,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            int overlay) {
        matrices.push();
        if (dockhand) matrices.translate(0, 0, -.5 / 16);
        model(FisheryCrewOutfitModels.head(personality), color, matrices, consumers, light, overlay);
        matrices.pop();
    }

    private static void model(
            Identifier id, int color, MatrixStack matrices, VertexConsumerProvider consumers, int light, int overlay) {
        var client = MinecraftClient.getInstance();
        client.getBlockRenderManager()
                .getModelRenderer()
                .render(
                        matrices.peek(),
                        consumers.getBuffer(RenderLayer.getSolid()),
                        FisheryContent.FISHERIES.getFirst().getDefaultState(),
                        client.getBakedModelManager().getModel(id),
                        ((color >> 16) & 255) / 255F,
                        ((color >> 8) & 255) / 255F,
                        (color & 255) / 255F,
                        light,
                        overlay);
    }
}
