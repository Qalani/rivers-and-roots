package dev.riversandroots.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Observe actual successful player placement, not an attempted use and not a beaver build. */
@Mixin(BlockItem.class)
public abstract class BeaverBlockPlacementMixin {
    // WrapOperation rather than Redirect: wrappers from several mods chain, while two Redirects of one call crash.
    @WrapOperation(
            method = "place(Lnet/minecraft/item/ItemPlacementContext;)Lnet/minecraft/util/ActionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/item/BlockItem;place(Lnet/minecraft/item/ItemPlacementContext;Lnet/minecraft/block/BlockState;)Z"))
    private boolean rememberPlacedBlock(
            BlockItem item, ItemPlacementContext context, BlockState state, Operation<Boolean> original) {
        // The original call keeps virtual dispatch for beds, tall blocks and other subclasses.
        boolean placed = original.call(item, context, state);
        if (placed && context.getPlayer() != null && context.getWorld() instanceof ServerWorld world)
            BeaverEngineering.recordPlayerPlacement(world, context.getPlayer(), context.getBlockPos());
        return placed;
    }
}
