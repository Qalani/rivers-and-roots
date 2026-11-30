package dev.riversandroots.client.render;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.client.RiversAndRootsClient;
import dev.riversandroots.client.model.WaterVoleEntityModel;
import dev.riversandroots.vole.WaterVoleEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public final class WaterVoleEntityRenderer extends MobEntityRenderer<WaterVoleEntity, WaterVoleEntityModel> {
    private static final Identifier[] TEXTURES = {
        RiversAndRoots.id("textures/entity/water_vole_0.png"),
        RiversAndRoots.id("textures/entity/water_vole_1.png"),
        RiversAndRoots.id("textures/entity/water_vole_2.png")
    };

    public WaterVoleEntityRenderer(EntityRendererFactory.Context context) {
        super(context, new WaterVoleEntityModel(context.getPart(RiversAndRootsClient.WATER_VOLE_LAYER)), .17F);
        addFeature(new WaterVoleFoodFeatureRenderer(this, context.getItemRenderer()));
    }

    @Override
    public Identifier getTexture(WaterVoleEntity vole) {
        return TEXTURES[Math.floorMod(vole.coatVariant(), TEXTURES.length)];
    }

    @Override
    protected void scale(WaterVoleEntity vole, MatrixStack matrices, float amount) {
        if (vole.isBaby()) matrices.scale(.65F, .65F, .65F);
    }
}
