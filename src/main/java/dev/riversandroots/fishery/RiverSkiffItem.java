package dev.riversandroots.fishery;

import java.util.List;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

/** A physical hull placed on loaded open water; workers are installed separately. */
public final class RiverSkiffItem extends Item {
    private final boolean transport;

    public RiverSkiffItem(Settings settings) {
        this(settings, false);
    }

    public RiverSkiffItem(Settings settings, boolean transport) {
        super(settings);
        this.transport = transport;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        String prefix = transport ? "item.riversandroots.transport_skiff." : "item.riversandroots.fishery_skiff.";
        tooltip.add(Text.translatable(prefix + "place_hint").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable(prefix + "crew_hint").formatted(Formatting.GRAY));
        if (transport) tooltip.add(Text.translatable(prefix + "upgrade_hint").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.fishery_skiff.recover_hint")
                .formatted(Formatting.GRAY));
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {
        ItemStack held = player.getStackInHand(hand);
        // Item.raycast reads terrain. Prove its complete short interaction corridor is loaded
        // before entering that vanilla routine; a missed placement must not generate chunks.
        if (!loadedPlacementRay(world, player)) return TypedActionResult.fail(held);
        var hit = raycast(world, player, RaycastContext.FluidHandling.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) return TypedActionResult.pass(held);
        BlockPos water = hit.getBlockPos();
        if (!world.isChunkLoaded(water) || !world.isChunkLoaded(water.up()) || !player.canModifyAt(world, water))
            return TypedActionResult.fail(held);
        if (!world.getFluidState(water).isIn(FluidTags.WATER)) {
            tell(player, "Aim at the water surface to launch the skiff.");
            return TypedActionResult.fail(held);
        }
        Vec3d position = Vec3d.of(water).add(.5, .91, .5);
        double half = transport ? .45 : .36;
        Box footprint = new Box(
                position.x - half,
                position.y,
                position.z - half,
                position.x + half,
                position.y + (transport ? .66 : .60),
                position.z + half);
        if (!world.getOtherEntities(null, footprint).isEmpty()) {
            tell(player, "Another boat or creature is in the way. Launch onto clear water.");
            return TypedActionResult.fail(held);
        }
        if (!world.isSpaceEmpty(footprint)) {
            tell(player, "The hull would hit a block here. Launch onto open water with room around it.");
            return TypedActionResult.fail(held);
        }
        if (world instanceof ServerWorld server) {
            String problem = FisheryManager.navigationProblem(server, water);
            if (problem != null) {
                tell(player, "Cannot launch here: " + problem + ".");
                return TypedActionResult.fail(held);
            }
            var skiff = (transport ? FisheryEntities.TRANSPORT_SKIFF : FisheryEntities.SKIFF).create(server);
            if (skiff == null) return TypedActionResult.fail(held);
            skiff.prepareUncrewed();
            skiff.refreshPositionAndAngles(position.x, position.y, position.z, player.getYaw(), 0);
            NbtCompound data = held.getOrDefault(DataComponentTypes.CUSTOM_DATA, NbtComponent.DEFAULT)
                    .copyNbt();
            if (data.contains("SkiffHealth"))
                skiff.setHealth(Math.clamp(data.getFloat("SkiffHealth"), 1, skiff.getMaxHealth()));
            if (held.contains(DataComponentTypes.CUSTOM_NAME))
                skiff.setCustomName(held.get(DataComponentTypes.CUSTOM_NAME));
            if (!server.spawnEntity(skiff)) return TypedActionResult.fail(held);
            held.decrementUnlessCreative(1, player);
            player.incrementStat(Stats.USED.getOrCreateStat(this));
            server.playSound(null, water, SoundEvents.ENTITY_BOAT_PADDLE_WATER, SoundCategory.NEUTRAL, .4F, 1.1F);
        }
        return TypedActionResult.success(held, world.isClient);
    }

    private static void tell(PlayerEntity player, String message) {
        if (!player.getWorld().isClient) player.sendMessage(net.minecraft.text.Text.literal(message), true);
    }

    static boolean loadedPlacementRay(World world, PlayerEntity player) {
        double reach = player.getBlockInteractionRange();
        if (!Double.isFinite(reach) || reach < 0 || reach > 64) return false;
        // Item.raycast uses the current interaction yaw, not LivingEntity's separately
        // synchronized head yaw used by getRotationVec(tickDelta). Match it exactly.
        Vec3d from = player.getEyePos(),
                to =
                        from.add(player.getRotationVector(player.getPitch(), player.getYaw())
                                .multiply(reach));
        // Include the final voxel and a one-cell border used by block/fluid collision shapes.
        for (int x = (net.minecraft.util.math.MathHelper.floor(Math.min(from.x, to.x)) - 1) >> 4;
                x <= (net.minecraft.util.math.MathHelper.floor(Math.max(from.x, to.x)) + 1) >> 4;
                x++)
            for (int z = (net.minecraft.util.math.MathHelper.floor(Math.min(from.z, to.z)) - 1) >> 4;
                    z <= (net.minecraft.util.math.MathHelper.floor(Math.max(from.z, to.z)) + 1) >> 4;
                    z++)
                if (!FisheryUpgrades.loaded(world, new BlockPos(x * 16, player.getBlockY(), z * 16))) return false;
        return true;
    }

    static ItemStack recovered(FisherySkiffEntity skiff) {
        ItemStack stack = new ItemStack(
                skiff.isWagon()
                        ? FisheryContent.CARGO_WAGON_ITEM
                        : skiff.isTransportSkiff() ? FisheryContent.TRANSPORT_SKIFF_ITEM : FisheryContent.SKIFF_ITEM);
        NbtCompound data = new NbtCompound();
        data.putFloat("SkiffHealth", skiff.getHealth());
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(data));
        if (skiff.hasCustomName()) stack.set(DataComponentTypes.CUSTOM_NAME, skiff.getCustomName());
        return stack;
    }
}
