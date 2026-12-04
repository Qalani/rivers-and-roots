package dev.riversandroots.client.render;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.client.RiversAndRootsClient;
import dev.riversandroots.client.model.WhiteTailedEagleEntityModel;
import dev.riversandroots.entity.WhiteTailedEagleEntity;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.util.Identifier;

public final class WhiteTailedEagleEntityRenderer
        extends MobEntityRenderer<WhiteTailedEagleEntity, WhiteTailedEagleEntityModel> {
    private static final Identifier TEXTURE = RiversAndRoots.id("textures/entity/white_tailed_eagle.png");

    public WhiteTailedEagleEntityRenderer(EntityRendererFactory.Context context) {
        super(
                context,
                new WhiteTailedEagleEntityModel(context.getPart(RiversAndRootsClient.WHITE_TAILED_EAGLE_LAYER)),
                .4F);
    }

    @Override
    public Identifier getTexture(WhiteTailedEagleEntity eagle) {
        return TEXTURE;
    }
}
