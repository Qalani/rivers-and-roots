package dev.riversandroots.mixin;

import dev.riversandroots.beaver.engineering.BeaverEngineering;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Observe actual successful player placement, not an attempted use and not a beaver build. */
@Mixin(BlockItem.class)
public abstract class BeaverBlockPlacementMixin {
    @Shadow
    protected abstract boolean place(ItemPlacementContext context, BlockState state);

    @Redirect(
            method = "place(Lnet/minecraft/item/ItemPlacementContext;)Lnet/minecraft/util/ActionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/item/BlockItem;place(Lnet/minecraft/item/ItemPlacementContext;Lnet/minecraft/block/BlockState;)Z"))
    private boolean rememberPlacedBlock(BlockItem item, ItemPlacementContext context, BlockState state) {
        // Virtual dispatch preserves special placement in beds, tall blocks and other subclasses.
        boolean placed = place(context, state);
        if (placed && context.getPlayer() != null && context.getWorld() instanceof ServerWorld world)
            BeaverEngineering.recordPlayerPlacement(world, context.getPlayer(), context.getBlockPos());
        return placed;
    }
}
