package dev.riversandroots.client.mixin;

import dev.riversandroots.client.survey.SurveyCameraController;
import dev.riversandroots.client.survey.TransportCameraController;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Suppress the player's hand/underwater overlay only for the temporary survey view. */
@Mixin(GameRenderer.class)
public abstract class SurveyGameRendererMixin {
    @Inject(method = "renderHand", at = @At("HEAD"), cancellable = true)
    private void riversandroots$surveyHasNoPlayerHand(
            Camera camera, float tickDelta, Matrix4f matrix, CallbackInfo info) {
        if (SurveyCameraController.isActive() || TransportCameraController.isActive()) info.cancel();
    }

    @Inject(method = "getBasicProjectionMatrix", at = @At("RETURN"))
    private void riversandroots$centerLiveWorldBesideSidebar(double fov, CallbackInfoReturnable<Matrix4f> info) {
        if (SurveyCameraController.isActive()) {
            Matrix4f matrix = info.getReturnValue();
            matrix.m20(matrix.m20() + SurveyCameraController.projectionOffsetX());
            matrix.m21(matrix.m21() + SurveyCameraController.projectionOffsetY());
        } else if (TransportCameraController.isActive()) {
            Matrix4f matrix = info.getReturnValue();
            matrix.m20(matrix.m20() + TransportCameraController.projectionOffsetX());
            matrix.m21(matrix.m21() + TransportCameraController.projectionOffsetY());
        }
    }
}
