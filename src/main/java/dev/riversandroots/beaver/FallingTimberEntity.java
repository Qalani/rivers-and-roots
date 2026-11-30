package dev.riversandroots.beaver;

import dev.riversandroots.mixin.DisplayEntityAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.AffineTransformation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A short lived, save-safe piece of one falling tree, rendered by vanilla's block display renderer. */
public final class FallingTimberEntity extends DisplayEntity.BlockDisplayEntity {
    public static final int FALL_DURATION = 32;
    private static final int MAX_DROPS = 16;
    private BlockState timber = Blocks.AIR.getDefaultState();
    private BlockPos offset = BlockPos.ORIGIN;
    private Direction direction = Direction.NORTH;
    private int elapsed;
    private boolean committed;
    private List<ItemStack> drops = new ArrayList<>();

    public FallingTimberEntity(EntityType<?> type, World world) {
        super(type, world);
        setNoGravity(true);
        setInvulnerable(true);
    }

    void configure(BlockPos pivot, BlockPos source, BlockState state, Direction fallDirection, List<ItemStack> loot) {
        timber = state;
        offset = source.subtract(pivot);
        direction = fallDirection;
        elapsed = 0;
        drops = new ArrayList<>();
        for (ItemStack stack : loot) if (!stack.isEmpty() && drops.size() < MAX_DROPS) drops.add(stack.copy());
        setPosition(pivot.getX() + .5, pivot.getY() + .5, pivot.getZ() + .5);
        initializeVisual();
    }

    /** Armed only after every display is present and all source blocks have been removed. */
    void commit() {
        committed = true;
    }

    public int fallTicks() {
        return elapsed;
    }

    public BlockState timberState() {
        return timber;
    }

    public int pendingItemCount() {
        return drops.stream().mapToInt(ItemStack::getCount).sum();
    }

    public Direction fallDirection() {
        return direction;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(getWorld() instanceof ServerWorld world)) return;
        // An uncommitted display can only exist during the same synchronous transaction.
        if (!committed) {
            discard();
            return;
        }
        elapsed = Math.min(FALL_DURATION, elapsed + 1);
        updateVisual();
        if (elapsed >= FALL_DURATION) {
            List<ItemStack> earned = drops;
            drops = new ArrayList<>();
            committed = false;
            Vec3d landing = partCenter();
            BlockPos cell = BlockPos.ofFloored(landing);
            // A chunk can unload during the animation. Never load it merely for a drop.
            if (!world.isChunkLoaded(cell) || !world.getWorldBorder().contains(cell)) landing = getPos().add(0, .35, 0);
            else
                landing = new Vec3d(
                        landing.x,
                        Math.max(
                                landing.y,
                                world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, cell.getX(), cell.getZ())
                                        + .15),
                        landing.z);
            if (world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS))
                for (ItemStack stack : earned) {
                    ItemEntity item = new ItemEntity(world, landing.x, landing.y, landing.z, stack);
                    item.setToDefaultPickupDelay();
                    world.spawnEntity(item);
                }
            if (timber.isIn(net.minecraft.registry.tag.BlockTags.LOGS))
                world.playSound(null, getBlockPos(), SoundEvents.BLOCK_WOOD_FALL, SoundCategory.NEUTRAL, .35f, .7f);
            discard();
        }
    }

    private float angle() {
        float t = (float) elapsed / FALL_DURATION;
        return (float) (Math.PI * .5) * t * t;
    }

    private Quaternionf rotation() {
        return new Quaternionf().rotationAxis(angle(), direction.getOffsetZ(), 0, -direction.getOffsetX());
    }

    public Vec3d partCenter() {
        Vector3f center = new Vector3f(offset.getX(), offset.getY(), offset.getZ());
        rotation().transform(center);
        return getPos().add(center.x, center.y, center.z);
    }

    private void updateVisual() {
        Quaternionf rotation = rotation();
        Vector3f translation = new Vector3f(offset.getX() - .5f, offset.getY() - .5f, offset.getZ() - .5f);
        rotation.transform(translation);
        DisplayEntityAccess access = (DisplayEntityAccess) (Object) this;
        access.riversandroots$setTreeTransformation(
                new AffineTransformation(translation, rotation, new Vector3f(1), new Quaternionf()));
        access.riversandroots$startTreeInterpolation(0);
    }

    private void initializeVisual() {
        NbtCompound visual = new NbtCompound();
        visual.putInt("interpolation_duration", 1);
        visual.putFloat("view_range", 1f);
        visual.putFloat("width", 64f);
        visual.putFloat("height", 64f);
        visual.put("block_state", NbtHelper.fromBlockState(timber));
        // Updating the vanilla tracked transform every tick preserves a shared arc;
        // interpolating only its end translation would pull the trunk apart mid-fall.
        // NBT is parsed only at initialization/reload, never for animation ticks.
        super.readCustomDataFromNbt(visual);
        updateVisual();
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putInt("TreeFallTicks", elapsed);
        nbt.putBoolean("TreeCommitted", committed);
        nbt.putLong("TreeOffset", offset.asLong());
        nbt.putString("TreeDirection", direction.getName());
        nbt.put("TreeState", NbtHelper.fromBlockState(timber));
        NbtList saved = new NbtList();
        for (ItemStack item : drops) if (!item.isEmpty()) saved.add(item.encode(getRegistryManager()));
        nbt.put("TreeDrops", saved);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        elapsed = MathHelper.clamp(nbt.getInt("TreeFallTicks"), 0, FALL_DURATION);
        committed = nbt.getBoolean("TreeCommitted");
        offset = BlockPos.fromLong(nbt.getLong("TreeOffset"));
        Direction saved = Direction.byName(nbt.getString("TreeDirection"));
        direction = saved != null && saved.getAxis().isHorizontal() ? saved : Direction.NORTH;
        timber = NbtHelper.toBlockState(
                getRegistryManager().getWrapperOrThrow(RegistryKeys.BLOCK), nbt.getCompound("TreeState"));
        drops = new ArrayList<>();
        NbtList savedDrops = nbt.getList("TreeDrops", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(savedDrops.size(), MAX_DROPS); i++)
            ItemStack.fromNbt(getRegistryManager(), savedDrops.get(i))
                    .filter(s -> !s.isEmpty())
                    .ifPresent(drops::add);
        if (Math.abs(offset.getX()) > BeaverTreeFelling.MAX_RADIUS
                || Math.abs(offset.getZ()) > BeaverTreeFelling.MAX_RADIUS
                || offset.getY() < 0
                || offset.getY() > BeaverTreeFelling.MAX_HEIGHT + 3) {
            committed = false;
            drops.clear();
        }
        initializeVisual();
    }
}
