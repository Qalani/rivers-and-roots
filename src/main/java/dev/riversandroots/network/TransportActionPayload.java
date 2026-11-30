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
        int hotbarSlot)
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
            DISABLE_RETURN = 11;
    public static final UUID NONE = new UUID(0, 0);
    public static final Id<TransportActionPayload> ID = new Id<>(RiversAndRoots.id("transport_action_v2"));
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
            },
            b -> {
                UUID session = b.readUuid();
                BlockPos hub = b.readBlockPos();
                int action = b.readVarInt();
                BlockPos source = b.readBlockPos();
                UUID sourceId = b.readUuid();
                BlockPos destination = b.readBlockPos();
                UUID destinationId = b.readUuid(), boat = b.readUuid();
                int slot = b.readVarInt();
                if (action < 0 || action > DISABLE_RETURN || slot < -1 || slot > 8)
                    throw new IllegalArgumentException("Invalid transport command");
                return new TransportActionPayload(
                        session, hub, action, source, sourceId, destination, destinationId, boat, slot);
            });

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
