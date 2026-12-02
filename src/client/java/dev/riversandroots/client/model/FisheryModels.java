package dev.riversandroots.client.model;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.util.Identifier;

/** Standalone animated components use Minecraft's normal atlas/resource-pack pipeline. */
public final class FisheryModels {
    public static final Identifier SKIFF = RiversAndRoots.id("block/fishery_skiff");
    public static final Identifier WHEEL = RiversAndRoots.id("block/fishery_paddlewheel");
    public static final Identifier TRANSPORT_SKIFF = RiversAndRoots.id("block/transport_skiff");
    public static final Identifier TRANSPORT_WHEEL = RiversAndRoots.id("block/transport_paddlewheel");
    public static final Identifier WAGON = RiversAndRoots.id("block/cargo_wagon");
    public static final Identifier WAGON_WHEEL = RiversAndRoots.id("block/cargo_wagon_wheel");
    public static final Identifier ROD = RiversAndRoots.id("block/fishery_rod");
    public static final Identifier BOBBER = RiversAndRoots.id("block/fishery_bobber");
    public static final Identifier CREW_BODY = RiversAndRoots.id("block/fishery_crew_body");
    public static final Identifier CREW_HEAD = RiversAndRoots.id("block/fishery_crew_head");
    public static final Identifier CREW_BROW = RiversAndRoots.id("block/fishery_crew_brow");
    public static final Identifier CARGO_CRATE = RiversAndRoots.id("block/river_cargo_crate");

    private FisheryModels() {}

    public static void register() {
        ModelLoadingPlugin.register(context -> context.addModels(
                SKIFF,
                WHEEL,
                TRANSPORT_SKIFF,
                TRANSPORT_WHEEL,
                WAGON,
                WAGON_WHEEL,
                ROD,
                BOBBER,
                CREW_BODY,
                CREW_HEAD,
                CREW_BROW,
                CARGO_CRATE));
        FisheryCrewOutfitModels.register();
    }
}
