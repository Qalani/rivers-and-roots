package dev.riversandroots.entity;

import net.minecraft.block.DispenserBlock;
import net.minecraft.block.dispenser.FallibleItemDispenserBehavior;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPointer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

/**
 * Player eggs respect the chunk limit; a full stretch of river still takes one more bird while a free stretch lies
 * along the water for a bird to move on to.
 */
public final class HeronSpawnEggItem extends SpawnEggItem {
    public HeronSpawnEggItem(EntityType<? extends MobEntity> type, int primary, int secondary, Settings settings) {
        super(type, primary, secondary, settings);
    }

    public void registerDispenser() {
        DispenserBlock.registerBehavior(this, new FallibleItemDispenserBehavior() {
            @Override
            protected ItemStack dispenseSilently(BlockPointer pointer, ItemStack stack) {
                Direction facing = pointer.state().get(DispenserBlock.FACING);
                BlockPos spawn = pointer.pos().offset(facing);
                setSuccess(false);
                if (!HeronPopulation.canPlace(pointer.world(), spawn)) return stack;
                var bird = getEntityType(stack)
                        .spawnFromItemStack(
                                pointer.world(),
                                stack,
                                null,
                                spawn,
                                SpawnReason.DISPENSER,
                                facing != Direction.UP,
                                false);
                if (bird != null) {
                    stack.decrement(1);
                    setSuccess(true);
                    pointer.world().emitGameEvent(null, GameEvent.ENTITY_PLACE, spawn);
                }
                return stack;
            }
        });
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        World world = context.getWorld();
        BlockPos clicked = context.getBlockPos();
        BlockPos spawn =
                world.getBlockState(clicked).getCollisionShape(world, clicked).isEmpty()
                        ? clicked
                        : clicked.offset(context.getSide());
        if (world instanceof ServerWorld server && !HeronPopulation.canPlace(server, spawn)) {
            explain(context.getPlayer());
            return ActionResult.FAIL;
        }
        return super.useOnBlock(context);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        BlockHitResult hit = raycast(world, player, RaycastContext.FluidHandling.SOURCE_ONLY);
        if (hit.getType() == HitResult.Type.BLOCK
                && world instanceof ServerWorld server
                && !HeronPopulation.canPlace(server, hit.getBlockPos())) {
            explain(player);
            return TypedActionResult.fail(player.getStackInHand(hand));
        }
        return super.use(world, player, hand);
    }

    private static void explain(PlayerEntity player) {
        if (player != null)
            player.sendMessage(
                    Text.literal(
                            "This river is full: herons need room (four per chunk, a few per stretch of river) or a free stretch to move on to."),
                    true);
    }
}
