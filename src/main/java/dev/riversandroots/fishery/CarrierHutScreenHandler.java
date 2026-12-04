package dev.riversandroots.fishery;

import dev.riversandroots.network.LandingNamePayload;
import dev.riversandroots.network.RenameLandingPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.screen.ArrayPropertyDelegate;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * The Porter Hut menu. Every edit goes through this live server-side menu; a client only names one of the
 * destinations it was offered when the menu opened, never a position. The menu shows one of the hut's routes at a
 * time, chosen by its viewer with the Route button; the sample slots are ghost slots over that route's filters, which
 * the Transport Hub's Cargo tab edits too.
 */
public final class CarrierHutScreenHandler extends ScreenHandler {
    public static final int PROPERTY_COUNT = 12;
    public static final int SEND_SLOT = 36, BACK_SLOT = SEND_SLOT + CargoFilter.SLOTS, SLOT_END = BACK_SLOT + 6;
    /** Menu-local layout, shared with the client screen. */
    public static final int WIDTH = 256,
            HEIGHT = 234,
            SAMPLE_Y = 92,
            SEND_X = 9,
            BACK_X = 139,
            INVENTORY_X = 48,
            INVENTORY_Y = 152;

    public static final int PAUSE = 0, RECALL = 1, UNLINK = 2, BRING_BACK = 3, DISMISS = 4, NEXT_ROUTE = 5, LINK = 100;

    /** One hut this one could carry to, as offered when the menu opened, and which route carries there (or -1). */
    public record Option(BlockPos pos, String name, int distance, String serves, int route) {
        static final PacketCodec<RegistryByteBuf, Option> CODEC = PacketCodec.tuple(
                BlockPos.PACKET_CODEC,
                Option::pos,
                PacketCodecs.string(64),
                Option::name,
                PacketCodecs.VAR_INT,
                Option::distance,
                PacketCodecs.string(64),
                Option::serves,
                PacketCodecs.VAR_INT,
                Option::route,
                Option::new);
    }

    public record Opening(BlockPos pos, String name, String serves, List<Option> options) {
        public static final PacketCodec<RegistryByteBuf, Opening> CODEC = PacketCodec.tuple(
                BlockPos.PACKET_CODEC,
                Opening::pos,
                PacketCodecs.string(64),
                Opening::name,
                PacketCodecs.string(64),
                Opening::serves,
                Option.CODEC.collect(PacketCodecs.toList(CarrierHutBlockEntity.MAX_OPTIONS)),
                Opening::options,
                Opening::new);

        public Opening {
            options = List.copyOf(options.subList(0, Math.min(options.size(), CarrierHutBlockEntity.MAX_OPTIONS)));
        }
    }

    private final PropertyDelegate properties;
    private final Opening opening;

    @Nullable
    private final CarrierHutBlockEntity hut;

    @Nullable
    private final UUID hutGeneration;

    private final List<BlockPos> offered = new ArrayList<>();
    /** The route this viewer is looking at; server side only, synced to the client as a property. */
    private int route;

    /** Client side: the layout and destinations come from the opening data, the rest from synced properties. */
    public CarrierHutScreenHandler(int syncId, PlayerInventory player, Opening opening) {
        this(syncId, player, opening, new ArrayPropertyDelegate(PROPERTY_COUNT), null);
    }

    CarrierHutScreenHandler(int syncId, PlayerInventory player, CarrierHutBlockEntity hut) {
        this(syncId, player, hut.getScreenOpeningData((ServerPlayerEntity) player.player), null, hut);
    }

    private CarrierHutScreenHandler(
            int syncId,
            PlayerInventory player,
            Opening opening,
            @Nullable PropertyDelegate properties,
            @Nullable CarrierHutBlockEntity hut) {
        super(CarrierContent.SCREEN_HANDLER, syncId);
        if (properties == null) properties = hut.properties(() -> route);
        checkDataCount(properties, PROPERTY_COUNT);
        this.opening = opening;
        this.properties = properties;
        this.hut = hut;
        this.hutGeneration = hut == null ? null : hut.generationId();
        for (var option : opening.options()) offered.add(option.pos());
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(player, col + row * 9 + 9, INVENTORY_X + col * 18, INVENTORY_Y + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(player, col, INVENTORY_X + col * 18, INVENTORY_Y + 58));
        addSamples(false, SEND_X);
        addSamples(true, BACK_X);
        addProperties(properties);
    }

    private void addSamples(boolean returning, int left) {
        Inventory samples = hut == null
                ? new SimpleInventory(CargoFilter.SLOTS)
                : new SimpleInventory(CargoFilter.SLOTS) {
                    @Override
                    public ItemStack getStack(int slot) {
                        return (returning ? hut.returnCargoFilter(route) : hut.cargoFilter(route)).sample(slot);
                    }
                };
        for (int i = 0; i < CargoFilter.SLOTS; i++)
            addSlot(new Slot(samples, i, left + i * 18, SAMPLE_Y) {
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
        return index >= SEND_SLOT && index < SLOT_END;
    }

    public Opening opening() {
        return opening;
    }

    public CarrierHutBlockEntity.Status status() {
        return CarrierHutBlockEntity.Status.of(properties.get(0));
    }

    public int porters() {
        return properties.get(1);
    }

    public boolean paused() {
        return properties.get(2) != 0;
    }

    public boolean returnCargoEnabled() {
        return properties.get(3) != 0;
    }

    public int pathLength() {
        return properties.get(4);
    }

    public int away() {
        return properties.get(5);
    }

    public boolean linked() {
        return properties.get(6) != 0;
    }

    /** The route this menu shows, 0 to 2. */
    public int route() {
        return properties.get(8);
    }

    public int linkedRoutes() {
        return properties.get(9);
    }

    /** Whether the route shown has a Cogling of its own. */
    public boolean staffed() {
        return properties.get(10) != 0;
    }

    /** Every Cogling out from this hut, on any route. */
    public int awayFromHut() {
        return properties.get(11);
    }

    public boolean hasSamples(boolean returning) {
        return getSlot(returning ? BACK_SLOT : SEND_SLOT).hasStack();
    }

    /** Ghost-slot clicks edit the hut's filter only; the cursor stack is never moved or consumed. */
    @Override
    public void onSlotClick(int slotIndex, int button, SlotActionType actionType, PlayerEntity player) {
        if (!isSampleSlot(slotIndex)) {
            super.onSlotClick(slotIndex, button, actionType, player);
            return;
        }
        if (hut == null || player.getWorld().isClient || !editable(player)) return;
        if (actionType != SlotActionType.PICKUP && actionType != SlotActionType.QUICK_MOVE) return;
        boolean returning = slotIndex >= BACK_SLOT;
        int slot = slotIndex - (returning ? BACK_SLOT : SEND_SLOT);
        ItemStack sample = actionType == SlotActionType.QUICK_MOVE || button == 1 ? ItemStack.EMPTY : getCursorStack();
        if (returning) hut.setReturnFilter(route, hut.returnCargoFilter(route).withSlot(slot, sample));
        else hut.setFilter(route, hut.cargoFilter(route).withSlot(slot, sample));
    }

    private boolean editable(PlayerEntity player) {
        return hut != null
                && player.currentScreenHandler == this
                && canUse(player)
                && player.canModifyAt(player.getWorld(), hut.getPos());
    }

    @Override
    public boolean canUse(PlayerEntity player) {
        if (hut == null) return true;
        if (!(player.getWorld() instanceof ServerWorld world)
                || hut.getWorld() != world
                || hut.isRemoved()
                || !hut.generationId().equals(hutGeneration)) return false;
        BlockPos pos = hut.getPos();
        return CarrierHutBlockEntity.loaded(world, pos) == hut && player.squaredDistanceTo(pos.toCenterPos()) <= 64;
    }

    @Override
    public boolean onButtonClick(PlayerEntity player, int id) {
        if (!(player instanceof ServerPlayerEntity server) || !editable(player)) return false;
        ServerWorld world = server.getServerWorld();
        String message;
        boolean accepted = true;
        switch (id) {
            case NEXT_ROUTE -> {
                route = (route + 1) % CarrierHutBlockEntity.MAX_ROUTES;
                String to = hut.destinationName(route);
                message = "Route " + (route + 1) + " of " + CarrierHutBlockEntity.MAX_ROUTES + ": "
                        + (hut.destination(route) == null
                                ? "not linked. Choose a hut to carry to."
                                : "carries to " + (to.isEmpty() ? "another hut" : to) + ".")
                        + (hut.destination(route) != null && !hut.staffed(route)
                                ? " Hire another Cogling to run it."
                                : "");
            }
            case PAUSE -> {
                hut.togglePaused(route);
                message = hut.paused(route)
                        ? "Route " + (route + 1) + " paused. Coglings already out finish their trip and wait at home."
                        : "Route " + (route + 1) + " resumed. Coglings set out as soon as there is cargo.";
            }
            case RECALL -> {
                accepted = hut.recall(route);
                message = accepted
                        ? "Coglings on route " + (route + 1) + " are walking home with what they carry."
                        : "No Cogling is out on route " + (route + 1) + ".";
            }
            case UNLINK -> {
                accepted = hut.clearRoute(route);
                message = accepted
                        ? "Route " + (route + 1)
                                + " cleared. Coglings that are out on it walk home with what they carry."
                        : "Route " + (route + 1) + " is not linked.";
            }
            case BRING_BACK -> {
                hut.setReturnCargoEnabled(route, !hut.returnCargoEnabled(route));
                message = hut.returnCargoEnabled(route)
                        ? "Bring back on: after unloading, Coglings carry the other hut's matching goods home."
                        : "Bring back off: Coglings walk home empty-handed.";
            }
            case DISMISS -> message = hut.dismissPorter(world);
            default -> {
                int index = id - LINK;
                if (index < 0 || index >= offered.size()) return false;
                var other = CarrierHutBlockEntity.loaded(world, offered.get(index));
                String problem = other == null
                        ? "That hut is no longer there. Close and reopen the menu."
                        : !player.canModifyAt(world, other.getPos())
                                ? "You cannot change that hut."
                                : hut.link(route, world, other);
                accepted = problem == null;
                message = accepted
                        ? "Route " + (route + 1) + " linked to " + other.name() + ": a "
                                + Math.max(0, hut.path(route).size() - 1)
                                + "-step footpath. "
                                + (hut.staffed(route)
                                        ? "Coglings set out when there is cargo."
                                        : "Hire another Cogling: every route needs its own.")
                        : problem;
            }
        }
        respond(server, accepted, message);
        return accepted;
    }

    /** Hut names share the landing rename message; see {@link RiverDeliveryScreenHandler#handleRename}. */
    public static boolean handleRename(ServerPlayerEntity player, RenameLandingPayload payload) {
        if (!(player.currentScreenHandler instanceof CarrierHutScreenHandler menu) || menu.syncId != payload.syncId())
            return false;
        if (!menu.editable(player)) {
            menu.respond(player, false, "Move beside this hut and reopen its menu to rename it.");
            return false;
        }
        String name = RiverDeliveryScreenHandler.validName(payload.name());
        if (name == null) {
            menu.respond(player, false, "Use up to 48 plain characters for the hut name.");
            return false;
        }
        menu.hut.setName(name.isEmpty() ? menu.hut.generatedName(player.getServerWorld()) : name);
        menu.respond(player, true, name.isEmpty() ? "Restored a generated hut name." : "Hut name saved.");
        return true;
    }

    private void respond(ServerPlayerEntity player, boolean accepted, String message) {
        if (hut == null || !ServerPlayNetworking.canSend(player, LandingNamePayload.ID)) {
            player.sendMessage(net.minecraft.text.Text.literal(message), true);
            return;
        }
        String name = hut.name();
        if (message.length() > 250) message = message.substring(0, 250);
        ServerPlayNetworking.send(player, new LandingNamePayload(syncId, name, accepted, message));
    }

    @Override
    public ItemStack quickMove(PlayerEntity player, int index) {
        if (index < 0 || index >= SEND_SLOT) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasStack()) return ItemStack.EMPTY;
        ItemStack actual = slot.getStack(), copy = actual.copy();
        if (index < 27) {
            if (!insertItem(actual, 27, 36, false)) return ItemStack.EMPTY;
        } else if (!insertItem(actual, 0, 27, false)) return ItemStack.EMPTY;
        if (actual.isEmpty()) slot.setStack(ItemStack.EMPTY);
        else slot.markDirty();
        return copy;
    }
}
