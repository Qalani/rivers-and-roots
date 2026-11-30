package dev.riversandroots.client.model;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogItem;
import net.fabricmc.fabric.api.object.builder.v1.client.model.FabricModelPredicateProviderRegistry;

/** Creative state variants use the same wood/cut textures that their placed blocks use. */
public final class RiverCreativeItemModels {
    private RiverCreativeItemModels() {}

    public static void register() {
        FabricModelPredicateProviderRegistry.register(
                BeaverContent.GNAWED_LOG_ITEM,
                RiversAndRoots.id("gnawed_variant"),
                (stack, world, entity, seed) -> GnawedLogItem.modelVariant(stack));
    }
}
