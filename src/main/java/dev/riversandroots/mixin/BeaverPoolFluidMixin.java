package dev.riversandroots.mixin;

import dev.riversandroots.beaver.engineering.BeaverStructures;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.FlowableFluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Managed sources keep their ownership and cannot seed permanent, untracked infinite-water cells. */
@Mixin(FlowableFluid.class)
public abstract class BeaverPoolFluidMixin {
    @Shadow
    private boolean receivesFlow(
            Direction face, BlockView world, BlockPos pos, BlockState state, BlockPos fromPos, BlockState fromState) {
        throw new AssertionError();
    }

    @Inject(method = "onScheduledTick", at = @At("HEAD"), cancellable = true)
    private void managedSourceTick(World world, BlockPos pos, FluidState state, CallbackInfo ci) {
        if (world.getBlockState(pos).isOf(BeaverStructures.POND_WATER)) ci.cancel();
    }

    @Inject(method = "flow", at = @At("HEAD"), cancellable = true)
    private void preserveManagedSource(
            WorldAccess world, BlockPos pos, BlockState state, Direction direction, FluidState fluid, CallbackInfo ci) {
        if (state.isOf(BeaverStructures.POND_WATER)) ci.cancel();
    }

    @Inject(method = "getUpdatedState", at = @At("RETURN"), cancellable = true)
    private void excludeOwnedSourcesFromInfiniteConversion(
            World world, BlockPos pos, BlockState state, CallbackInfoReturnable<FluidState> cir) {
        FluidState result = cir.getReturnValue();
        if (!result.isIn(FluidTags.WATER)
                || !result.isStill()
                || state.getFluidState().isIn(FluidTags.WATER)
                        && state.getFluidState().isStill()) return;
        boolean managed = false;
        int naturalSources = 0, maxLevel = 0;
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos other = pos.offset(d);
            if (!world.isChunkLoaded(other)) continue;
            BlockState neighbour = world.getBlockState(other);
            FluidState fluid = neighbour.getFluidState();
            if (!fluid.isIn(FluidTags.WATER) || !receivesFlow(d, world, pos, state, other, neighbour)) continue;
            if (neighbour.isOf(BeaverStructures.POND_WATER)) {
                managed = true;
                continue;
            }
            if (fluid.isStill()) naturalSources++;
            maxLevel = Math.max(maxLevel, fluid.getLevel());
        }
        if (!managed || naturalSources >= 2) return;
        BlockPos above = pos.up();
        BlockState roof = world.getBlockState(above);
        if (roof.getFluidState().isIn(FluidTags.WATER)
                && !roof.isOf(BeaverStructures.POND_WATER)
                && receivesFlow(Direction.UP, world, pos, state, above, roof))
            cir.setReturnValue(Fluids.FLOWING_WATER.getFlowing(8, true));
        else
            cir.setReturnValue(
                    maxLevel <= 1
                            ? Fluids.EMPTY.getDefaultState()
                            : Fluids.FLOWING_WATER.getFlowing(maxLevel - 1, false));
    }
}
