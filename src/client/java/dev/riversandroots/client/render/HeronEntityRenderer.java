package dev.riversandroots.client.render;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.client.RiversAndRootsClient;
import dev.riversandroots.client.model.HeronEntityModel;
import dev.riversandroots.entity.HeronEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.util.Identifier;

public final class HeronEntityRenderer extends MobEntityRenderer<HeronEntity, HeronEntityModel> {
    private static final Identifier TEXTURE = RiversAndRoots.id("textures/entity/heron.png");

    public HeronEntityRenderer(EntityRendererFactory.Context context) {
        super(context, new HeronEntityModel(context.getPart(RiversAndRootsClient.HERON_LAYER)), 0.3F);
        addFeature(new HeronFishFeatureRenderer(this, context.getItemRenderer()));
    }

    @Override
    public Identifier getTexture(HeronEntity entity) {
        return TEXTURE;
    }
}
