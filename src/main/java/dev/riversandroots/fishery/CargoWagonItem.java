package dev.riversandroots.fishery;

import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * An empty Cargo Wagon, set down on drivable ground; its River Crew driver is seated separately. Used on a Wagon
 * Depot or Hitching Post, it parks in that bay's lane in front.
 */
public final class CargoWagonItem extends Item {
    public CargoWagonItem(Settings settings) {
        super(settings);
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(
                Text.translatable("item.riversandroots.cargo_wagon.place_hint").formatted(Formatting.GRAY));
        tooltip.add(
                Text.translatable("item.riversandroots.cargo_wagon.crew_hint").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.transport_skiff.upgrade_hint")
                .formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.cargo_wagon.recover_hint")
                .formatted(Formatting.GRAY));
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        World world = context.getWorld();
        PlayerEntity player = context.getPlayer();
        BlockPos clicked = context.getBlockPos();
        if (!FisheryUpgrades.loaded(world, clicked) || player != null && !player.canModifyAt(world, clicked))
            return ActionResult.FAIL;
        BlockPos cell = target(world, clicked, context.getSide());
        if (cell == null) {
            tell(player, "Set the wagon down on firm ground with headroom, or use it on a Wagon Depot's bay.");
            return ActionResult.FAIL;
        }
        String problem = LandRoutes.problem(world, cell);
        if (problem != null) {
            tell(player, "Cannot set the wagon down here: " + problem + ".");
            return ActionResult.FAIL;
        }
        double floor = LandRoutes.floor(world, cell);
        Vec3d position = new Vec3d(cell.getX() + .5, floor + LandRoutes.RIDE, cell.getZ() + .5);
        double half = FisheryEntities.CARGO_WAGON.getWidth() * .5;
        Box footprint = new Box(
                position.x - half,
                position.y,
                position.z - half,
                position.x + half,
                position.y + FisheryEntities.CARGO_WAGON.getHeight(),
                position.z + half);
        if (!world.getOtherEntities(null, footprint).isEmpty()) {
            tell(player, "Another wagon or creature is in the way. Set it down on clear ground.");
            return ActionResult.FAIL;
        }
        if (!world.isSpaceEmpty(footprint)) {
            tell(player, "The wagon would hit a block here. Set it down with room around it.");
            return ActionResult.FAIL;
        }
        if (world instanceof ServerWorld server) {
            var wagon = FisheryEntities.CARGO_WAGON.create(server);
            if (wagon == null) return ActionResult.FAIL;
            ItemStack held = context.getStack();
            wagon.prepareUncrewed();
            wagon.refreshPositionAndAngles(position.x, position.y, position.z, heading(world, clicked, player), 0);
            NbtCompound data = held.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT)
                    .copyNbt();
            if (data.contains("SkiffHealth"))
                wagon.setHealth(Math.clamp(data.getFloat("SkiffHealth"), 1, wagon.getMaxHealth()));
            if (held.contains(DataComponentTypes.CUSTOM_NAME))
                wagon.setCustomName(held.get(DataComponentTypes.CUSTOM_NAME));
            if (!server.spawnEntity(wagon)) return ActionResult.FAIL;
            if (player != null) {
                held.decrementUnlessCreative(1, player);
                player.incrementStat(Stats.USED.getOrCreateStat(this));
            } else held.decrement(1);
            server.playSound(null, cell, SoundEvents.BLOCK_WOOD_PLACE, SoundCategory.NEUTRAL, .6F, .9F);
        }
        return ActionResult.success(world.isClient);
    }

    /** A depot or hitching post places the wagon in its own lane; anything else, on the face that was used. */
    @Nullable
    private static BlockPos target(World world, BlockPos clicked, Direction side) {
        BlockState state = world.getBlockState(clicked);
        if (state.getBlock() instanceof WagonDepotBlock)
            return clicked.offset(state.get(RiverDeliveryLandingBlock.FACING));
        if (state.getBlock() instanceof HitchingPostBlock) return clicked.offset(state.get(HitchingPostBlock.FACING));
        BlockPos cell = clicked.offset(side);
        if (LandRoutes.drivable(world, cell)) return cell;
        // A low block such as a slab or carpet is ridden from its own cell.
        if (LandRoutes.drivable(world, clicked)) return clicked;
        return side == Direction.UP ? cell : null;
    }

    /** Faces a depot's lane outward, like a docked wagon; otherwise the way the player looks. */
    private static float heading(World world, BlockPos clicked, @Nullable PlayerEntity player) {
        BlockState state = world.getBlockState(clicked);
        if (state.getBlock() instanceof WagonDepotBlock)
            return FisheryFleet.yaw(state.get(RiverDeliveryLandingBlock.FACING));
        if (state.getBlock() instanceof HitchingPostBlock) return FisheryFleet.yaw(state.get(HitchingPostBlock.FACING));
        return player == null ? 0 : player.getYaw();
    }

    private static void tell(@Nullable PlayerEntity player, String message) {
        if (player != null && !player.getWorld().isClient) player.sendMessage(Text.literal(message), true);
    }
}
