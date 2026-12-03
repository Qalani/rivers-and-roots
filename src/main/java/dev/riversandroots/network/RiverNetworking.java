package dev.riversandroots.network;

import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

public final class RiverNetworking {
    private RiverNetworking() {}

    public static void register() {
        PayloadTypeRegistry.playS2C().register(JournalPayload.ID, JournalPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(HabitatVisualPayload.ID, HabitatVisualPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(RiverHealthPayload.ID, RiverHealthPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(RestorationPayload.ID, RestorationPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BeaverSurveyPayload.ID, BeaverSurveyPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BeaverSitesPayload.ID, BeaverSitesPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(FisherySurveyPayload.ID, FisherySurveyPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RestorationActionPayload.ID, RestorationActionPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(RestorationTrackingPayload.ID, RestorationTrackingPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(TransportHubPayload.ID, TransportHubPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(TransportActionPayload.ID, TransportActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RenameLandingPayload.ID, RenameLandingPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(LandingNamePayload.ID, LandingNamePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(LandingRoutePayload.ID, LandingRoutePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                RenameLandingPayload.ID, (payload, context) -> context.server().execute(() -> {
                    // One rename message serves both menus; each checks it is the player's open menu.
                    if (!dev.riversandroots.fishery.RiverDeliveryScreenHandler.handleRename(context.player(), payload))
                        dev.riversandroots.fishery.CarrierHutScreenHandler.handleRename(context.player(), payload);
                }));
    }

    public static void openJournal(ServerPlayerEntity player, String title, List<String> pages) {
        if (ServerPlayNetworking.canSend(player, JournalPayload.ID)) {
            ServerPlayNetworking.send(player, new JournalPayload(title, pages));
        } else {
            player.sendMessage(Text.literal(title + "\n" + (pages.isEmpty() ? "" : pages.getFirst())), false);
        }
    }

    public static void visual(ServerPlayerEntity player, HabitatVisualPayload payload) {
        if (ServerPlayNetworking.canSend(player, HabitatVisualPayload.ID)) ServerPlayNetworking.send(player, payload);
    }
}
