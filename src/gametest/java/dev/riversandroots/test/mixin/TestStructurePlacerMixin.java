package dev.riversandroots.test.mixin;

import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestStructurePlacer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Starts each GameTest batch on untouched ground well away from the previous one.
 *
 * <p>The headless test server lays every batch out on one continuous grid without clearing it, five or six blocks
 * apart. Beaver tests reshape terrain well beyond their 48-block templates (ponds, dams, colony anchors), so a later
 * test could find an earlier test's terrain on its doorstep. Vanilla's alternative, clearing and reusing positions,
 * only clears each template's box and would leave that debris in place.
 */
@Mixin(TestStructurePlacer.class)
abstract class TestStructurePlacerMixin {
    /** Larger than any beaver habitat or pool radius (64 and 48 blocks), with room to spare. */
    private static final int BATCH_GAP = 256;

    @Shadow
    @Final
    private BlockPos origin;

    @Shadow
    @Final
    private BlockPos.Mutable mutablePos;

    @Shadow
    private Box box;

    @Shadow
    private int testsInCurrentRow;

    @Shadow
    @Final
    private boolean clearBeforeBatch;

    @Inject(method = "onBatch", at = @At("HEAD"))
    private void riversandroots$startBatchOnFreshGround(ServerWorld world, CallbackInfo ci) {
        if (clearBeforeBatch || mutablePos.equals(origin)) return;
        // Skip past the current row (its depth is the row's bounding box) plus a wide gap.
        mutablePos.set(origin.getX(), origin.getY(), mutablePos.getZ() + (int) box.getLengthZ() + BATCH_GAP);
        box = new Box(mutablePos);
        testsInCurrentRow = 0;
    }
}
