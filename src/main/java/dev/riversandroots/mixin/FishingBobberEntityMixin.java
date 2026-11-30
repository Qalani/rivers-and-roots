package dev.riversandroots.mixin;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.block.ReedFishing;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedState;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Local hooks keep other loot-table edits, rod enchantments and vanilla treasure
 * eligibility intact. No global player Luck effect or loot-table replacement is used.
 */
@Mixin(FishingBobberEntity.class)
public abstract class FishingBobberEntityMixin {
    @Shadow
    private int waitCountdown;

    @Unique
    private int riversAndRoots$previousWait;

    @Inject(method = "tickFishingLogic", at = @At("HEAD"))
    private void riversAndRoots$rememberWait(BlockPos pos, CallbackInfo ci) {
        riversAndRoots$previousWait = waitCountdown;
    }

    @Inject(method = "tickFishingLogic", at = @At("TAIL"))
    private void riversAndRoots$adjustNewWait(BlockPos pos, CallbackInfo ci) {
        FishingBobberEntity bobber = (FishingBobberEntity) (Object) this;
        // Scale only a newly generated wait: scaling every tick would compound the
        // bonus exponentially and could make the hook's bite window impossible to use.
        if (riversAndRoots$previousWait <= 0 && waitCountdown > 0 && bobber.getWorld() instanceof ServerWorld world) {
            boolean reeds = ReedFishing.hasNearbyReeds(world, pos, RiversAndRoots.CONFIG.reedFishingRadius);
            WatershedState habitat = WatershedManager.getState(world, pos);
            double multiplier = ReedFishing.waitMultiplier(
                    reeds,
                    habitat,
                    RiversAndRoots.CONFIG.reedCatchRateBonus,
                    RiversAndRoots.CONFIG.thrivingCatchRateBonus,
                    RiversAndRoots.CONFIG.sparseCatchRatePenalty);
            waitCountdown = Math.max(1, (int) Math.round(waitCountdown * multiplier));
        }
    }

    @ModifyArg(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/loot/context/LootContextParameterSet$Builder;luck(F)Lnet/minecraft/loot/context/LootContextParameterSet$Builder;"),
            index = 0)
    private float riversAndRoots$localFishingLuck(float vanillaLuck) {
        FishingBobberEntity bobber = (FishingBobberEntity) (Object) this;
        if (bobber.getWorld() instanceof ServerWorld world
                && ReedFishing.hasNearbyReeds(world, bobber.getBlockPos(), RiversAndRoots.CONFIG.reedFishingRadius)) {
            return vanillaLuck + RiversAndRoots.CONFIG.reedFishingLuckBonus;
        }
        return vanillaLuck;
    }
}
