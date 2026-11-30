package dev.riversandroots.client.render;

import net.minecraft.client.render.entity.DisplayEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;

/** Uses Minecraft's real block-display rendering and transform interpolation. */
public final class FallingTimberEntityRenderer extends DisplayEntityRenderer.BlockDisplayEntityRenderer {
    public FallingTimberEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
    }
}
