package dev.riversandroots.test.mixin;

import com.google.common.collect.ImmutableList;
import dev.riversandroots.test.GameTestIsolation;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTestBatch;
import net.minecraft.test.TestRunContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clears what finished tests left behind before each GameTest batch starts. */
@Mixin(TestRunContext.class)
abstract class TestRunContextMixin {
    @Shadow
    @Final
    ServerWorld world;

    @Shadow
    private ImmutableList<GameTestBatch> batches;

    @Inject(method = "runBatch", at = @At("HEAD"))
    private void riversandroots$isolateBatch(int batchIndex, CallbackInfo ci) {
        if (batchIndex < batches.size()) GameTestIsolation.beforeBatch(world);
    }
}
