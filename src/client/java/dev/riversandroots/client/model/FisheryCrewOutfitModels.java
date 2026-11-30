package dev.riversandroots.client.model;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.fishery.FisheryCrewPersonality;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.util.Identifier;

/** Small atlas-backed accessories; the worker's identity, not a render-time random roll, selects them. */
public final class FisheryCrewOutfitModels {
    private static final String[] STYLES = {"shy", "show_off", "grumbler", "storyteller"};
    private static final Identifier[] HEAD = new Identifier[4], BODY = new Identifier[4], BADGE = new Identifier[4];

    static {
        for (int i = 0; i < 4; i++) {
            HEAD[i] = RiversAndRoots.id("block/crew_" + STYLES[i] + "_hat");
            BODY[i] = RiversAndRoots.id("block/crew_" + STYLES[i] + "_outfit");
            BADGE[i] = RiversAndRoots.id("block/crew_badge_" + i);
        }
    }

    private FisheryCrewOutfitModels() {}

    public static Identifier head(FisheryCrewPersonality personality) {
        return HEAD[personality.id()];
    }

    public static Identifier body(FisheryCrewPersonality personality) {
        return BODY[personality.id()];
    }

    public static Identifier badge(int variant) {
        return BADGE[Math.floorMod(variant, 4)];
    }

    public static void register() {
        ModelLoadingPlugin.register(context -> {
            context.addModels(HEAD);
            context.addModels(BODY);
            context.addModels(BADGE);
        });
    }
}
