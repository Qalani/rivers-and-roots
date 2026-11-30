package dev.riversandroots.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import dev.riversandroots.beaver.engineering.BeaverRiverCondition;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidDrainable;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BucketItem;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BucketItem.class)
public abstract class BeaverBucketPlacementMixin {
    @Inject(method = "placeFluid", at = @At("RETURN"))
    private void preservePlayerFluid(
            @Nullable PlayerEntity player,
            World world,
            BlockPos pos,
            @Nullable BlockHitResult hit,
            CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()
                && player != null
                && world instanceof ServerWorld server
                && !world.getFluidState(pos).isEmpty()) BeaverEngineering.recordPlayerPlacement(server, player, pos);
    }

    // WrapOperation rather than Redirect so other mods can also wrap fluid draining.
    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/block/FluidDrainable;tryDrainFluid(Lnet/minecraft/entity/player/PlayerEntity;Lnet/minecraft/world/WorldAccess;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Lnet/minecraft/item/ItemStack;"))
    private ItemStack refreshDrainedRiver(
            FluidDrainable drainable,
            @Nullable PlayerEntity player,
            WorldAccess world,
            BlockPos pos,
            BlockState state,
            Operation<ItemStack> original) {
        ItemStack result = original.call(drainable, player, world, pos, state);
        // The water changed, but a waterlogged slab, stair or other owned structure
        // may remain. Invalidate habitat evidence without erasing its protection.
        if (!result.isEmpty() && world instanceof ServerWorld server) BeaverRiverCondition.invalidate(server, pos);
        return result;
    }
}
