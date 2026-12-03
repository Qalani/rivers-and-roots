package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.UUID;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

/** Only selections cross the wire; the server supplies every inventory stack and route decision. */
public record TransportActionPayload(
        UUID session,
        BlockPos hub,
        int action,
        BlockPos source,
        UUID sourceGeneration,
        BlockPos destination,
        UUID destinationGeneration,
        UUID boat,
        int hotbarSlot,
        int sampleSlot)
        implements CustomPayload {
    public static final int CLOSE = 0,
            REFRESH = 1,
            LINK = 2,
            ASSIGN = 3,
            PAUSE = 4,
            RETURN = 5,
            CLEAR = 6,
            FILTER = 7,
            PING = 8,
            RETURN_FILTER = 9,
            ENABLE_RETURN = 10,
            DISABLE_RETURN = 11,
            /**
             * Sets one sample slot of the source's own cargo filter from the player's inventory slot in
             * {@code hotbarSlot} (0–35), or clears it with -1. {@code sampleSlot} 0–5 is Send, 6–11 Bring back.
             */
            SAMPLE = 12,
            /**
             * Shows another of the source's routes, numbered from 0 in {@code sampleSlot}; every later command for
             * that stop edits the route shown. The choice is this player's own and lasts while the hub is open.
             */
            ROUTE = 13;
    /** Inventory slots a sample may be copied from: the hotbar and the three main rows. */
    public static final int INVENTORY_SLOTS = 36, SAMPLE_SLOTS = 12;

    public static final UUID NONE = new UUID(0, 0);
    public static final Id<TransportActionPayload> ID = new Id<>(RiversAndRoots.id("transport_action_v4"));
    public static final PacketCodec<RegistryByteBuf, TransportActionPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeBlockPos(p.hub);
                b.writeVarInt(p.action);
                b.writeBlockPos(p.source);
                b.writeUuid(p.sourceGeneration);
                b.writeBlockPos(p.destination);
                b.writeUuid(p.destinationGeneration);
                b.writeUuid(p.boat);
                b.writeVarInt(p.hotbarSlot);
                b.writeVarInt(p.sampleSlot);
            },
            b -> {
                UUID session = b.readUuid();
                BlockPos hub = b.readBlockPos();
                int action = b.readVarInt();
                BlockPos source = b.readBlockPos();
                UUID sourceId = b.readUuid();
                BlockPos destination = b.readBlockPos();
                UUID destinationId = b.readUuid(), boat = b.readUuid();
                int slot = b.readVarInt(), sample = b.readVarInt();
                if (action < 0
                        || action > ROUTE
                        || slot < -1
                        || slot >= (action == SAMPLE ? INVENTORY_SLOTS : 9)
                        || sample < 0
                        || sample >= SAMPLE_SLOTS) throw new IllegalArgumentException("Invalid transport command");
                return new TransportActionPayload(
                        session, hub, action, source, sourceId, destination, destinationId, boat, slot, sample);
            });

    /** Every command except {@link #SAMPLE}, which also names the sample slot it edits. */
    public TransportActionPayload(
            UUID session,
            BlockPos hub,
            int action,
            BlockPos source,
            UUID sourceGeneration,
            BlockPos destination,
            UUID destinationGeneration,
            UUID boat,
            int hotbarSlot) {
        this(session, hub, action, source, sourceGeneration, destination, destinationGeneration, boat, hotbarSlot, 0);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
