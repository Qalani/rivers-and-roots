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
    /** Idle gestures: villager-style folded arms, and a lid that blinks or droops over the glowing eye. */
    public static final Identifier FOLDED_ARMS = RiversAndRoots.id("block/fishery_dockhand_folded_arms");

    public static final Identifier EYELID = RiversAndRoots.id("block/fishery_dockhand_eyelid");
    /** Carrier's Hut props: a tied sack, a woven basket and a shoulder yoke, each centred on its own origin. */
    public static final Identifier SACK = RiversAndRoots.id("block/carrier_sack");

    public static final Identifier BASKET = RiversAndRoots.id("block/carrier_basket");
    public static final Identifier YOKE = RiversAndRoots.id("block/carrier_yoke");
    /** The rope a yoke basket hangs on, 4.6 pixels long, from its top end down. */
    public static final Identifier ROPE = RiversAndRoots.id("block/carrier_rope");

    private FisheryDockhandModels() {}

    public static void register() {
        ModelLoadingPlugin.register(
                context -> context.addModels(BODY, HEAD, ARM, LEG, FOLDED_ARMS, EYELID, SACK, BASKET, YOKE, ROPE));
    }
}
