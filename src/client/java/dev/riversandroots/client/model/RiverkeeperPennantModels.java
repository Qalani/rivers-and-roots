package dev.riversandroots.client.model;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.riverkeeper.RiverkeeperPennants;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.util.Identifier;

/** Atlas-backed geometry lets resource packs replace the mast, cloth and stitched emblem. */
public final class RiverkeeperPennantModels {
    public static final Identifier MAST = RiversAndRoots.id("block/riverkeeper_pennant_mast");
    public static final Identifier ROOT = RiversAndRoots.id("block/riverkeeper_pennant_root");
    public static final Identifier MIDDLE = RiversAndRoots.id("block/riverkeeper_pennant_middle");
    public static final Identifier TIP = RiversAndRoots.id("block/riverkeeper_pennant_tip");
    public static final Identifier EMBLEM = RiversAndRoots.id("block/riverkeeper_pennant_emblem");

    private RiverkeeperPennantModels() {}

    public static void register() {
        ModelLoadingPlugin.register(context -> context.addModels(MAST, ROOT, MIDDLE, TIP, EMBLEM));
        ColorProviderRegistry.ITEM.register(
                (stack, tint) -> tint == 0 ? 0xFF000000 | RiverkeeperPennants.color(stack) : -1,
                RiverkeeperPennants.BOAT_PENNANT);
    }
}
