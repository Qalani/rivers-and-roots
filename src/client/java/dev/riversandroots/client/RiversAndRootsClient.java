package dev.riversandroots.client;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.client.model.BeaverDamModels;
import dev.riversandroots.client.model.BeaverEngineeringModels;
import dev.riversandroots.client.model.BeaverEntityModel;
import dev.riversandroots.client.model.BeaverLodgeModels;
import dev.riversandroots.client.model.FisheryModels;
import dev.riversandroots.client.model.HeronEntityModel;
import dev.riversandroots.client.model.RiverCreativeItemModels;
import dev.riversandroots.client.render.BeaverEntityRenderer;
import dev.riversandroots.client.render.HeronEntityRenderer;
import dev.riversandroots.client.survey.SurveyBeaverOverlay;
import dev.riversandroots.client.survey.SurveyBeaverSites;
import dev.riversandroots.client.survey.SurveyCameraController;
import dev.riversandroots.client.survey.SurveyTaskTracker;
import dev.riversandroots.client.survey.SurveyWorldHighlights;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.network.BeaverSurveyPayload;
import dev.riversandroots.network.HabitatVisualPayload;
import dev.riversandroots.network.JournalPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.network.RestorationTrackingPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.model.EntityModelLayer;

public final class RiversAndRootsClient implements ClientModInitializer {
    public static final EntityModelLayer HERON_LAYER = new EntityModelLayer(RiversAndRoots.id("heron"), "main");
    public static final EntityModelLayer BEAVER_LAYER = new EntityModelLayer(RiversAndRoots.id("beaver"), "main");
    public static final EntityModelLayer WHITE_TAILED_EAGLE_LAYER =
            new EntityModelLayer(RiversAndRoots.id("white_tailed_eagle"), "main");
    public static final EntityModelLayer WATER_VOLE_LAYER =
            new EntityModelLayer(RiversAndRoots.id("water_vole"), "main");

    @Override
    public void onInitializeClient() {
        BeaverLodgeModels.register();
        BeaverDamModels.register();
        BeaverEngineeringModels.register();
        RiverCreativeItemModels.register();
        FisheryModels.register();
        dev.riversandroots.client.model.RiverkeeperPennantModels.register();
        dev.riversandroots.client.model.FisheryDockhandModels.register();
        EntityRendererRegistry.register(
                dev.riversandroots.fishery.FisheryEntities.SKIFF,
                dev.riversandroots.client.render.FisherySkiffEntityRenderer::new);
        EntityRendererRegistry.register(
                dev.riversandroots.fishery.FisheryEntities.TRANSPORT_SKIFF,
                dev.riversandroots.client.render.FisherySkiffEntityRenderer::new);
        EntityRendererRegistry.register(
                dev.riversandroots.fishery.FisheryEntities.CARGO_WAGON,
                dev.riversandroots.client.render.FisherySkiffEntityRenderer::new);
        EntityRendererRegistry.register(
                dev.riversandroots.fishery.FisheryEntities.DOCKHAND,
                dev.riversandroots.client.render.FisheryDockhandEntityRenderer::new);
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(
                dev.riversandroots.fishery.RiverDeliveryContent.SCREEN_HANDLER, RiverDeliveryScreen::new);
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(
                dev.riversandroots.fishery.TransportSkiffModules.SCREEN_HANDLER, TransportSkiffScreen::new);
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(
                dev.riversandroots.fishery.CarrierContent.SCREEN_HANDLER,
                dev.riversandroots.client.survey.CarrierHutScreen::new);
        net.minecraft.client.render.block.entity.BlockEntityRendererFactories.register(
                dev.riversandroots.fishery.FisheryContent.BLOCK_ENTITY,
                dev.riversandroots.client.render.SustainableFisheryRenderer::new);
        SurveyTaskTracker.initialize();
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.REED_BED, RenderLayer.getCutout());
        BlockRenderLayerMap.INSTANCE.putBlock(WetlandContent.RUSHES, RenderLayer.getCutout());
        // Worn marks are see-through shading over the ground, so grass, sand or gravel shows through.
        BlockRenderLayerMap.INSTANCE.putBlocks(
                RenderLayer.getTranslucent(),
                dev.riversandroots.fishery.PathWear.RUTS,
                dev.riversandroots.fishery.PathWear.FOOTPRINTS);
        BlockRenderLayerMap.INSTANCE.putBlock(WetlandContent.MARSH_IRIS, RenderLayer.getCutout());
        BlockRenderLayerMap.INSTANCE.putBlock(RestorationContent.RIVER_SURVEY_TABLE, RenderLayer.getCutout());
        BlockRenderLayerMap.INSTANCE.putBlock(RestorationContent.BRUSHWOOD_BUNDLE, RenderLayer.getCutout());
        BlockRenderLayerMap.INSTANCE.putBlock(
                dev.riversandroots.riverkeeper.RiverkeeperBuildings.HABITAT_BASKET, RenderLayer.getCutout());
        BlockRenderLayerMap.INSTANCE.putBlock(
                dev.riversandroots.riverkeeper.RiverkeeperBuildings.LANTERN, RenderLayer.getCutout());
        EntityModelLayerRegistry.registerModelLayer(HERON_LAYER, HeronEntityModel::getTexturedModelData);
        EntityRendererRegistry.register(ModEntities.HERON, HeronEntityRenderer::new);
        EntityModelLayerRegistry.registerModelLayer(
                WHITE_TAILED_EAGLE_LAYER, dev.riversandroots.client.model.WhiteTailedEagleModelData::create);
        EntityRendererRegistry.register(
                ModEntities.WHITE_TAILED_EAGLE, dev.riversandroots.client.render.WhiteTailedEagleEntityRenderer::new);
        EntityModelLayerRegistry.registerModelLayer(BEAVER_LAYER, BeaverEntityModel::getTexturedModelData);
        EntityRendererRegistry.register(BeaverContent.BEAVER, BeaverEntityRenderer::new);
        EntityModelLayerRegistry.registerModelLayer(
                WATER_VOLE_LAYER, dev.riversandroots.client.model.WaterVoleEntityModel::getTexturedModelData);
        EntityRendererRegistry.register(
                dev.riversandroots.vole.WaterVoleContent.WATER_VOLE,
                dev.riversandroots.client.render.WaterVoleEntityRenderer::new);
        EntityRendererRegistry.register(
                BeaverContent.FALLING_TIMBER, dev.riversandroots.client.render.FallingTimberEntityRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(JournalPayload.ID, (payload, context) -> context.client()
                .execute(() -> context.client().setScreen(new FieldJournalScreen(payload.title(), payload.pages()))));
        ClientPlayNetworking.registerGlobalReceiver(HabitatVisualPayload.ID, (payload, context) -> context.client()
                .execute(() -> HabitatVisualEffects.accept(payload, context.client())));
        ClientPlayNetworking.registerGlobalReceiver(
                dev.riversandroots.network.RiverHealthPayload.ID, (payload, context) -> context.client()
                        .execute(() -> HabitatVisualEffects.accept(payload, context.client())));
        ClientPlayNetworking.registerGlobalReceiver(RestorationPayload.ID, (payload, context) -> context.client()
                .execute(() -> SurveyCameraController.accept(payload, context.client())));
        ClientPlayNetworking.registerGlobalReceiver(BeaverSurveyPayload.ID, (payload, context) -> context.client()
                .execute(() -> SurveyBeaverOverlay.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(BeaverSitesPayload.ID, (payload, context) -> context.client()
                .execute(() -> SurveyBeaverSites.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(
                dev.riversandroots.network.FisherySurveyPayload.ID, (payload, context) -> context.client()
                        .execute(() -> dev.riversandroots.client.survey.SurveyFishPatches.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(
                RestorationTrackingPayload.ID, (payload, context) -> context.client()
                        .execute(() -> SurveyTaskTracker.accept(payload, context.client())));
        ClientPlayNetworking.registerGlobalReceiver(
                dev.riversandroots.network.TransportHubPayload.ID, (payload, context) -> context.client()
                        .execute(() -> dev.riversandroots.client.survey.TransportCameraController.accept(
                                payload, context.client())));
        ClientPlayNetworking.registerGlobalReceiver(
                dev.riversandroots.network.LandingNamePayload.ID,
                (payload, context) -> context.client().execute(() -> {
                    RiverDeliveryScreen.acceptName(payload);
                    dev.riversandroots.client.survey.CarrierHutScreen.accept(payload);
                }));
        ClientPlayNetworking.registerGlobalReceiver(
                dev.riversandroots.network.LandingRoutePayload.ID,
                (payload, context) -> context.client().execute(() -> RiverDeliveryScreen.acceptRoute(payload)));
        ClientTickEvents.END_CLIENT_TICK.register(HabitatVisualEffects::tick);
        ClientTickEvents.END_CLIENT_TICK.register(SurveyCameraController::tick);
        ClientTickEvents.END_CLIENT_TICK.register(dev.riversandroots.client.survey.TransportCameraController::tick);
        ClientTickEvents.END_CLIENT_TICK.register(SurveyTaskTracker::tick);
        HudRenderCallback.EVENT.register(SurveyTaskTracker::renderHud);
        WorldRenderEvents.LAST.register(SurveyWorldHighlights::render);
        WorldRenderEvents.LAST.register(dev.riversandroots.client.survey.TransportWorldOverlay::render);
        WorldRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, hit) -> !SurveyCameraController.isActive()
                && !dev.riversandroots.client.survey.TransportCameraController.isActive());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            HabitatVisualEffects.clear();
            SurveyCameraController.disconnected(client);
            SurveyTaskTracker.disconnected();
            dev.riversandroots.client.survey.TransportCameraController.disconnected(client);
        });
        RiversAndRoots.LOGGER.info(
                "Rivers and Roots client ready: herons, beavers, water voles and individual Coglings.");
    }
}
