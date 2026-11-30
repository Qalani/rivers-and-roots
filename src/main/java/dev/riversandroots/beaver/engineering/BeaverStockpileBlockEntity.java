package dev.riversandroots.beaver.engineering;

import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** One authoritative shared store. A visual tier is not a separate inventory. */
public final class BeaverStockpileBlockEntity extends BlockEntity {
    // Clearing a wooded footprint must not deadlock because construction has not begun yet.
    public static final int CAPACITY = 65536;
    private int timber;
    private @Nullable UUID colony;

    public BeaverStockpileBlockEntity(BlockPos pos, BlockState state) {
        super(BeaverStructures.STOCKPILE_ENTITY, pos, state);
    }

    public int timber() {
        return timber;
    }

    public @Nullable UUID colony() {
        return colony;
    }

    public boolean bind(UUID id) {
        if (colony != null && !colony.equals(id)) return false;
        colony = id;
        markDirty();
        return true;
    }

    public int deposit(int quantity) {
        int accepted = Math.min(Math.max(0, quantity), CAPACITY - timber);
        if (accepted > 0) {
            timber += accepted;
            changed();
        }
        return accepted;
    }

    public boolean consume(int quantity) {
        if (quantity <= 0 || timber < quantity) return false;
        timber -= quantity;
        changed();
        return true;
    }

    public static int levelFor(int amount) {
        return amount <= 0 ? 0 : amount < 32 ? 1 : amount < 96 ? 2 : 3;
    }

    public String levelName() {
        return switch (levelFor(timber)) {
            case 0 -> "Empty";
            case 1 -> "Low";
            case 2 -> "Stocked";
            default -> "Overflowing";
        };
    }

    public void synchronize() {
        changed();
    }

    private void changed() {
        markDirty();
        if (world != null && !world.isClient) {
            BlockState current = world.getBlockState(pos);
            int level = levelFor(timber);
            if (current.isOf(BeaverStructures.STOCKPILE) && current.get(BeaverStockpileBlock.LEVEL) != level)
                world.setBlockState(pos, current.with(BeaverStockpileBlock.LEVEL, level), Block.NOTIFY_ALL);
        }
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putInt("Timber", timber);
        if (colony != null) nbt.putUuid("Colony", colony);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        timber = Math.clamp(nbt.getInt("Timber"), 0, CAPACITY);
        colony = nbt.containsUuid("Colony") ? nbt.getUuid("Colony") : null;
        if (world != null && !world.isClient) changed();
    }
}
