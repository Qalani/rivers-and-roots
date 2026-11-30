package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.UUID;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

/** Every mutation refers to a server-issued table or fieldwork session. */
public record RestorationActionPayload(UUID session, BlockPos table, int action, int range, String taskKey)
        implements CustomPayload {
    public static final int REFRESH = 0,
            CLAIM = 1,
            CLOSE = 2,
            SET_RANGE = 3,
            TRACK = 4,
            UNTRACK = 5,
            REDEEM = 6,
            REQUEST_BEAVER_SITES = 7,
            REQUEST_FISH_PATCHES = 8;
    public static final Id<RestorationActionPayload> ID = new Id<>(RiversAndRoots.id("restoration_action"));

    public RestorationActionPayload(UUID session, BlockPos table, int action) {
        this(session, table, action, 0, "");
    }

    public RestorationActionPayload {
        table = table.toImmutable();
        taskKey = taskKey.length() > 80 ? taskKey.substring(0, 80) : taskKey;
    }

    public static final PacketCodec<RegistryByteBuf, RestorationActionPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeBlockPos(p.table);
                b.writeByte(p.action);
                b.writeVarInt(p.range);
                b.writeString(p.taskKey, 80);
            },
            b -> new RestorationActionPayload(
                    b.readUuid(), b.readBlockPos(), b.readUnsignedByte(), b.readVarInt(), b.readString(80)));

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
