package dev.riversandroots.fishery;

import dev.riversandroots.network.LandingNamePayload;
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

/** All controls are validated by the current nearby server-side menu. Filter slot is a read-only sample. */
public final class RiverDeliveryScreenHandler extends ScreenHandler {
    public static final int PROPERTY_COUNT = 20, FILTER_SLOT = 63;
    private final Inventory inventory;
    private final PropertyDelegate properties;

    @Nullable
    private final RiverDeliveryLandingBlockEntity landing;

    @Nullable
    private final UUID landingGeneration;

    public RiverDeliveryScreenHandler(int syncId, PlayerInventory player) {
        this(syncId, player, new SimpleInventory(27), new ArrayPropertyDelegate(PROPERTY_COUNT), null);
    }

    public RiverDeliveryScreenHandler(int syncId, PlayerInventory player, RiverDeliveryLandingBlockEntity landing) {
        this(syncId, player, landing, landing.properties(), landing);
    }

    private RiverDeliveryScreenHandler(
            int syncId,
            PlayerInventory player,
            Inventory inventory,
            PropertyDelegate properties,
            @Nullable RiverDeliveryLandingBlockEntity landing) {
        super(RiverDeliveryContent.SCREEN_HANDLER, syncId);
        checkSize(inventory, 27);
        checkDataCount(properties, PROPERTY_COUNT);
        this.inventory = inventory;
        this.properties = properties;
        this.landing = landing;
        this.landingGeneration = landing == null ? null : landing.generationId();
        inventory.onOpen(player.player);
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9, 35 + col * 18, 82 + row * 18));
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new Slot(player, col + row * 9 + 9, 35 + col * 18, 154 + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(player, col, 35 + col * 18, 212));
        Inventory sample = landing == null
                ? new SimpleInventory(1)
                : new SimpleInventory(1) {
                    @Override
                    public ItemStack getStack(int slot) {
                        return landing.filterStack();
                    }
                };
        addSlot(new Slot(sample, 0, 184, 43) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return false;
            }

            @Override
            public boolean canTakeItems(PlayerEntity player) {
                return false;
            }
        });
        addProperties(properties);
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
            case 0 -> {
                landing.togglePaused();
                yield true;
            }
            case 1 -> landing.requestReturn();
            case 2 -> landing.clearRoute();
            case 3 -> {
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
        landing.setLandingName(name);
        for (ServerPlayerEntity viewer : player.getServerWorld().getPlayers()) {
            if (viewer.currentScreenHandler instanceof RiverDeliveryScreenHandler menu
                    && menu.landing == landing
                    && menu.canUse(viewer))
                menu.confirmName(
                        viewer, true, name.isEmpty() ? "Restored the default landing name." : "Landing name saved.");
        }
        return true;
    }

    @Nullable
    private static String validName(@Nullable String supplied) {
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
