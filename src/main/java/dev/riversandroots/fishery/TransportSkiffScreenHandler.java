package dev.riversandroots.fishery;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ArrayPropertyDelegate;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import org.jetbrains.annotations.Nullable;

/**
 * Fixed slot identities keep open menus synchronized when capacity is upgraded. The hold shows two rows: twelve slots
 * can be unlocked, and a few more stay visible so cargo saved in them when holds were larger can still be taken out.
 */
public final class TransportSkiffScreenHandler extends ScreenHandler {
    public static final int CARGO = 54, SPEED_SLOT = 54, CAPACITY_SLOT = 55, PLAYER_START = 56, SLOT_COUNT = 92;
    public static final int VISIBLE_CARGO = 18, CARGO_TOP = 24, PLAYER_TOP = 80, HOTBAR_TOP = 138;
    private final Inventory cargo, modules;
    private final PropertyDelegate properties;

    @Nullable
    private final FisherySkiffEntity boat;

    public TransportSkiffScreenHandler(int syncId, PlayerInventory player) {
        this(
                syncId,
                player,
                new SimpleInventory(CARGO) {
                    @Override
                    public int getMaxCountPerStack() {
                        return TransportSkiffModules.STACK_LIMIT;
                    }
                },
                new SimpleInventory(2),
                new ArrayPropertyDelegate(4),
                null);
    }

    public TransportSkiffScreenHandler(int syncId, PlayerInventory player, FisherySkiffEntity boat) {
        this(
                syncId,
                player,
                boat,
                boat.moduleInventory(),
                new PropertyDelegate() {
                    @Override
                    public int size() {
                        return 4;
                    }

                    @Override
                    public int get(int index) {
                        return switch (index) {
                            case 0 -> boat.availableCargoSlots();
                            case 1 -> boat.speedTier();
                            case 2 -> boat.capacityTier();
                            case 3 -> boat.deliveryParcelLimit();
                            default -> 0;
                        };
                    }

                    @Override
                    public void set(int index, int value) {}
                },
                boat);
    }

    private TransportSkiffScreenHandler(
            int syncId,
            PlayerInventory player,
            Inventory cargo,
            Inventory modules,
            PropertyDelegate properties,
            @Nullable FisherySkiffEntity boat) {
        super(TransportSkiffModules.SCREEN_HANDLER, syncId);
        checkSize(cargo, CARGO);
        checkSize(modules, 2);
        checkDataCount(properties, 4);
        this.cargo = cargo;
        this.modules = modules;
        this.properties = properties;
        this.boat = boat;
        cargo.onOpen(player.player);
        for (int index = 0; index < CARGO; index++) {
            final int slot = index;
            addSlot(new Slot(cargo, index, 8 + index % 9 * 18, CARGO_TOP + Math.min(index / 9, 1) * 18) {
                @Override
                public boolean canInsert(ItemStack stack) {
                    return slot < availableCargoSlots();
                }
                // An older save's overflow stack in the shown rows stays removable rather than hidden. Storage
                // beyond them is never shown; deliveries unload it and a broken hull drops it.
                @Override
                public boolean isEnabled() {
                    return slot < VISIBLE_CARGO && (slot < availableCargoSlots() || hasStack());
                }
            });
        }
        for (int socket = 0; socket < 2; socket++) {
            final int index = socket;
            addSlot(new Slot(modules, index, 202, index == 0 ? 42 : 96) {
                @Override
                public int getMaxItemCount() {
                    return 1;
                }

                @Override
                public boolean canInsert(ItemStack stack) {
                    return TransportSkiffModules.tier(
                                            stack,
                                            index == 0
                                                    ? TransportSkiffModules.Kind.SPEED
                                                    : TransportSkiffModules.Kind.CAPACITY)
                                    > 0
                            && (boat == null || boat.canSetTransportModule(index, stack));
                }

                @Override
                public boolean canTakeItems(PlayerEntity player) {
                    return boat == null || boat.canSetTransportModule(index, ItemStack.EMPTY);
                }
            });
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(player, col + row * 9 + 9, 8 + col * 18, PLAYER_TOP + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(player, col, 8 + col * 18, HOTBAR_TOP));
        addProperties(properties);
    }

    public int availableCargoSlots() {
        return Math.clamp(
                properties.get(0), TransportSkiffModules.BASE_CARGO_SLOTS, TransportSkiffModules.MAX_UNLOCKED_SLOTS);
    }

    public int speedTier() {
        return Math.clamp(properties.get(1), 0, 4);
    }

    public int capacityTier() {
        return Math.clamp(properties.get(2), 0, 4);
    }

    public int parcelLimit() {
        return Math.clamp(properties.get(3), 16, 64);
    }

    @Override
    public boolean canUse(PlayerEntity player) {
        return cargo.canPlayerUse(player) && (boat == null || boat.isTransportSkiff());
    }

    @Override
    public void onSlotClick(int slot, int button, SlotActionType action, PlayerEntity player) {
        if (!canUse(player)) return;
        if (boat != null
                && (slot == SPEED_SLOT || slot == CAPACITY_SLOT)
                && action == SlotActionType.PICKUP
                && (button == 0 || button == 1)
                && canUse(player)) {
            ItemStack cursor = getCursorStack();
            int socket = slot - SPEED_SLOT;
            // Exchange a higher module atomically. Removing the old module first would momentarily
            // lower capacity, so ordinary extraction remains blocked while upper rows contain cargo.
            if (cursor.getCount() == 1 && boat.canSetTransportModule(socket, cursor) && !cursor.isEmpty()) {
                ItemStack previous = modules.getStack(socket).copy();
                if (boat.setTransportModule(socket, cursor.copy())) {
                    setCursorStack(previous);
                    sendContentUpdates();
                    return;
                }
            }
        }
        super.onSlotClick(slot, button, action, player);
    }

    @Override
    public ItemStack quickMove(PlayerEntity player, int index) {
        if (index < 0 || index >= slots.size() || !canUse(player)) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasStack() || !slot.canTakeItems(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getStack(), original = stack.copy();
        if (index < PLAYER_START) {
            if (!insertItem(stack, PLAYER_START, SLOT_COUNT, true)) return ItemStack.EMPTY;
        } else {
            int target = TransportSkiffModules.tier(stack, TransportSkiffModules.Kind.SPEED) > 0
                    ? SPEED_SLOT
                    : TransportSkiffModules.tier(stack, TransportSkiffModules.Kind.CAPACITY) > 0 ? CAPACITY_SLOT : -1;
            if (target >= 0
                    && !slots.get(target).hasStack()
                    && slots.get(target).canInsert(stack)) {
                if (!insertItem(stack, target, target + 1, false)) return ItemStack.EMPTY;
            } else if (!insertItem(stack, 0, availableCargoSlots(), false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setStack(ItemStack.EMPTY);
        else slot.markDirty();
        return original;
    }

    @Override
    public void onClosed(PlayerEntity player) {
        super.onClosed(player);
        cargo.onClose(player);
    }
}
