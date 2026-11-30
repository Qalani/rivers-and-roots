package dev.riversandroots.client.model;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.util.Identifier;

/** Articulated parts retain the same resource-pack-aware block atlas materials as the skiff operator. */
public final class FisheryDockhandModels {
    public static final Identifier BODY = RiversAndRoots.id("block/fishery_dockhand_body");
    public static final Identifier HEAD = RiversAndRoots.id("block/fishery_dockhand_head");
    public static final Identifier ARM = RiversAndRoots.id("block/fishery_dockhand_arm");
    public static final Identifier LEG = RiversAndRoots.id("block/fishery_dockhand_leg");

    private FisheryDockhandModels() {}

    public static void register() {
        ModelLoadingPlugin.register(context -> context.addModels(BODY, HEAD, ARM, LEG));
    }
}
