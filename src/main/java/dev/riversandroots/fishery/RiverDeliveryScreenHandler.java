package dev.riversandroots.fishery;

import dev.riversandroots.network.LandingNamePayload;
import dev.riversandroots.network.LandingRoutePayload;
import dev.riversandroots.network.RenameLandingPayload;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ArrayPropertyDelegate;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * All controls are validated by the current nearby server-side menu. The menu shows one of the stop's routes at a
 * time, chosen by its viewer with the Route button, and every control edits that route. The sample slots are ghost
 * slots: clicking one with an item copies that item into the route's cargo filter without taking it, and clicking
 * with an empty hand clears it.
 */
public final class RiverDeliveryScreenHandler extends ScreenHandler {
    public static final int PROPERTY_COUNT = 27,
            FILTER_SLOT = 63,
            RETURN_FILTER_SLOT = FILTER_SLOT + CargoFilter.SLOTS,
            FILTER_END = RETURN_FILTER_SLOT + CargoFilter.SLOTS;
    /** Menu-local layout of the two sample grids, three columns by two rows each. */
    public static final int FILTER_X = 232, FILTER_Y = 94, RETURN_FILTER_Y = 146;

    private final Inventory inventory;
    private final PropertyDelegate properties;

    @Nullable
    private final RiverDeliveryLandingBlockEntity landing;

    @Nullable
    private final UUID landingGeneration;

    private final PlayerEntity viewer;

    @Nullable
    private String sentDestinationName;
    /** The route this viewer is looking at; server side only, synced to the client as a property. */
    private int route;

    public static final int PAUSE = 0, RETURN = 1, CLEAR = 2, ROTATE = 3, BRING_BACK = 4, NEXT_ROUTE = 5;

    public RiverDeliveryScreenHandler(int syncId, PlayerInventory player) {
        this(syncId, player, new SimpleInventory(27), new ArrayPropertyDelegate(PROPERTY_COUNT), null);
    }

    public RiverDeliveryScreenHandler(int syncId, PlayerInventory player, RiverDeliveryLandingBlockEntity landing) {
        this(syncId, player, landing, null, landing);
    }

    private RiverDeliveryScreenHandler(
            int syncId,
            PlayerInventory player,
            Inventory inventory,
            @Nullable PropertyDelegate properties,
            @Nullable RiverDeliveryLandingBlockEntity landing) {
        super(RiverDeliveryContent.SCREEN_HANDLER, syncId);
        if (properties == null) properties = landing.properties(() -> route);
        checkSize(inventory, 27);
        checkDataCount(properties, PROPERTY_COUNT);
        this.inventory = inventory;
        this.properties = properties;
        this.landing = landing;
        this.landingGeneration = landing == null ? null : landing.generationId();
        this.viewer = player.player;
        inventory.onOpen(player.player);
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9, 35 + col * 18, 82 + row * 18));
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(player, col + row * 9 + 9, 35 + col * 18, 154 + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(player, col, 35 + col * 18, 212));
        addSamples(landing, false, FILTER_Y);
        addSamples(landing, true, RETURN_FILTER_Y);
        addProperties(properties);
    }

    private void addSamples(@Nullable RiverDeliveryLandingBlockEntity landing, boolean returning, int top) {
        Inventory samples = landing == null
                ? new SimpleInventory(CargoFilter.SLOTS)
                : new SimpleInventory(CargoFilter.SLOTS) {
                    @Override
                    public ItemStack getStack(int slot) {
                        return (returning ? landing.returnCargoFilter(route) : landing.cargoFilter(route)).sample(slot);
                    }
                };
        for (int i = 0; i < CargoFilter.SLOTS; i++)
            addSlot(new Slot(samples, i, FILTER_X + (i % 3) * 18, top + (i / 3) * 18) {
                @Override
                public boolean canInsert(ItemStack stack) {
                    return false;
                }

                @Override
                public boolean canTakeItems(PlayerEntity player) {
                    return false;
                }
            });
    }

    public static boolean isSampleSlot(int index) {
        return index >= FILTER_SLOT && index < FILTER_END;
    }

    /** Ghost-slot clicks edit the filter only; the cursor stack is never moved or consumed. */
    @Override
    public void onSlotClick(
            int slotIndex, int button, net.minecraft.screen.slot.SlotActionType actionType, PlayerEntity player) {
        if (!isSampleSlot(slotIndex)) {
            super.onSlotClick(slotIndex, button, actionType, player);
            return;
        }
        if (landing == null
                || player.getWorld().isClient
                || player.currentScreenHandler != this
                || !canUse(player)
                || !player.canModifyAt(player.getWorld(), landing.getPos())) return;
        if (actionType != net.minecraft.screen.slot.SlotActionType.PICKUP
                && actionType != net.minecraft.screen.slot.SlotActionType.QUICK_MOVE) return;
        boolean returning = slotIndex >= RETURN_FILTER_SLOT;
        int slot = slotIndex - (returning ? RETURN_FILTER_SLOT : FILTER_SLOT);
        // Shift-click or right-click clears; a left click copies the carried item, or clears with an empty hand.
        ItemStack sample = actionType == net.minecraft.screen.slot.SlotActionType.QUICK_MOVE || button == 1
                ? ItemStack.EMPTY
                : getCursorStack();
        if (returning)
            landing.setReturnFilter(route, landing.returnCargoFilter(route).withSlot(slot, sample));
        else landing.setFilter(route, landing.cargoFilter(route).withSlot(slot, sample));
    }

    /** Sends the destination's name with the usual menu updates, only when it changes. */
    @Override
    public void sendContentUpdates() {
        super.sendContentUpdates();
        if (landing == null || !(viewer instanceof ServerPlayerEntity player)) return;
        String name = landing.destinationName(route);
        if (name.equals(sentDestinationName) || !ServerPlayNetworking.canSend(player, LandingRoutePayload.ID)) return;
        sentDestinationName = name;
        ServerPlayNetworking.send(player, new LandingRoutePayload(syncId, name));
    }

    /** The route this menu shows, counted from 0. */
    public int route() {
        return properties.get(23);
    }

    /** How many routes the Route button pages through: one per berth, plus any left linked past that. */
    public int routeSlots() {
        return Math.max(1, properties.get(24));
    }

    public int linkedRoutes() {
        return properties.get(25);
    }

    /** Boats at this stop on every route; {@link #assignedBoats} counts the shown route's only. */
    public int allBoats() {
        return properties.get(26);
    }

    public int statusId() {
        return properties.get(0);
    }

    public boolean paused() {
        return properties.get(1) != 0;
    }

    @Nullable
    public BlockPos destination() {
        return properties.get(2) == 0
                ? null
                : new BlockPos(
                        (properties.get(12) << 16) | (properties.get(3) & 65535),
                        properties.get(4),
                        (properties.get(13) << 16) | (properties.get(5) & 65535));
    }

    public boolean hasWorker() {
        return properties.get(6) != 0;
    }

    public boolean hasBoat() {
        return properties.get(7) != 0;
    }

    public int routeLength() {
        return properties.get(8);
    }

    public int travelIndex() {
        return properties.get(9);
    }

    public ItemStack filterStack() {
        return getSlot(FILTER_SLOT).getStack().copy();
    }

    public boolean hasFilter(boolean returning) {
        return !getSlot(returning ? RETURN_FILTER_SLOT : FILTER_SLOT).getStack().isEmpty();
    }

    public boolean returnCargoEnabled() {
        return properties.get(20) != 0;
    }

    /** A route change or release waits for the fleet to come home. */
    public boolean routeChangePending() {
        return properties.get(21) != 0;
    }

    public boolean canClearRoute() {
        return properties.get(10) != 0;
    }

    public int deliveryCount() {
        return properties.get(11);
    }

    public int boatCount() {
        return properties.get(14);
    }

    public int berthCount() {
        return properties.get(15);
    }

    public int routeRange() {
        return properties.get(16);
    }

    public int handlingTicks() {
        return properties.get(17);
    }

    public boolean canRotateLanding() {
        return properties.get(18) != 0;
    }

    public net.minecraft.util.math.Direction facing() {
        return net.minecraft.util.math.Direction.byId(properties.get(19));
    }

    /** True for a Wagon Depot's menu, so its wording speaks of wagons, bays and open ground. */
    public boolean land() {
        return properties.get(22) != 0;
    }

    @Override
    public boolean canUse(PlayerEntity player) {
        if (landing == null) return inventory.canPlayerUse(player);
        if (!(player.getWorld() instanceof ServerWorld world)
                || landing.getWorld() != world
                || landing.isRemoved()
                || !landing.generationId().equals(landingGeneration)) return false;
        BlockPos pos = landing.getPos();
        return world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                && world.getBlockEntity(pos) == landing
                && inventory.canPlayerUse(player);
    }

    @Override
    public boolean onButtonClick(PlayerEntity player, int id) {
        if (landing == null
                || player.currentScreenHandler != this
                || !canUse(player)
                || !player.canModifyAt(player.getWorld(), landing.getPos())) return false;
        return switch (id) {
            case PAUSE -> {
                landing.togglePaused(route);
                yield true;
            }
            case RETURN -> landing.requestReturn(route);
            case CLEAR -> landing.clearRoute(route) || landing.requestClear(route);
            case NEXT_ROUTE -> {
                route = (route + 1) % Math.max(1, landing.visibleRoutes());
                yield true;
            }
            case ROTATE -> {
                String blocker = landing.rotationBlocker();
                if (!blocker.isEmpty()) {
                    player.sendMessage(net.minecraft.text.Text.literal(blocker), true);
                    yield false;
                }
                boolean rotated = landing.rotateTowardWater();
                player.sendMessage(
                        net.minecraft.text.Text.literal(
                                rotated
                                        ? "Landing turned toward open water. Follow the copper arrow."
                                        : "No clear surface water found beside this landing. Clear the water beside its deck first."),
                        true);
                yield rotated;
            }
            case BRING_BACK -> {
                landing.setReturnCargoEnabled(route, !landing.returnCargoEnabled(route));
                yield true;
            }
            default -> false;
        };
    }
    /** All network edits resolve through a live menu; a client never supplies a landing position. */
    public static boolean handleRename(ServerPlayerEntity player, RenameLandingPayload payload) {
        if (!(player.currentScreenHandler instanceof RiverDeliveryScreenHandler menu)
                || menu.syncId != payload.syncId()) return false;
        return menu.rename(player, payload.name());
    }

    private boolean rename(ServerPlayerEntity player, String supplied) {
        if (landing == null
                || player.currentScreenHandler != this
                || !canUse(player)
                || !player.canModifyAt(player.getWorld(), landing.getPos())) {
            confirmName(player, false, "Move beside this landing and reopen its menu to rename it.");
            return false;
        }
        String name = validName(supplied);
        if (name == null) {
            confirmName(player, false, "Use up to 48 plain characters for the landing name.");
            return false;
        }
        // An empty field restores a generated name, so the hub never shows two identical default labels.
        landing.setLandingName(name.isEmpty() ? landing.generatedName(player.getServerWorld()) : name);
        for (ServerPlayerEntity viewer : player.getServerWorld().getPlayers()) {
            if (viewer.currentScreenHandler instanceof RiverDeliveryScreenHandler menu
                    && menu.landing == landing
                    && menu.canUse(viewer))
                menu.confirmName(
                        viewer, true, name.isEmpty() ? "Restored a generated landing name." : "Landing name saved.");
        }
        return true;
    }

    @Nullable
    static String validName(@Nullable String supplied) {
        if (supplied == null || supplied.length() > RenameLandingPayload.MAX_NAME_LENGTH) return null;
        for (int i = 0; i < supplied.length(); ) {
            int codePoint = supplied.codePointAt(i);
            int type = Character.getType(codePoint);
            if (Character.isISOControl(codePoint)
                    || type == Character.FORMAT
                    || type == Character.SURROGATE
                    || codePoint == '\u00a7') return null;
            i += Character.charCount(codePoint);
        }
        return supplied.strip();
    }

    private void confirmName(ServerPlayerEntity player, boolean accepted, String message) {
        if (landing == null || !ServerPlayNetworking.canSend(player, LandingNamePayload.ID)) return;
        String name = landing.getDisplayName().getString();
        if (name.length() > 120) name = name.substring(0, 120);
        ServerPlayNetworking.send(player, new LandingNamePayload(syncId, name, accepted, message));
    }

    @Override
    public ItemStack quickMove(PlayerEntity player, int index) {
        if (index < 0 || index >= FILTER_SLOT) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasStack()) return ItemStack.EMPTY;
        ItemStack actual = slot.getStack(), copy = actual.copy();
        if (index < 27) {
            if (!insertItem(actual, 27, 63, true)) return ItemStack.EMPTY;
        } else if (!insertItem(actual, 0, 27, false)) return ItemStack.EMPTY;
        if (actual.isEmpty()) slot.setStack(ItemStack.EMPTY);
        else slot.markDirty();
        return copy;
    }

    @Override
    public void onClosed(PlayerEntity player) {
        super.onClosed(player);
        inventory.onClose(player);
    }
}
