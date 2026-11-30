package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.UUID;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Small independent updates keep the chosen work site visible in the normal player view. */
public record RestorationTrackingPayload(
        UUID session,
        BlockPos table,
        Identifier dimension,
        int range,
        int status,
        long revision,
        String message,
        @Nullable RestorationPayload.TaskView task)
        implements CustomPayload {
    public static final int ACTIVE = 0, SCANNING = 1, CLEARED = 2;
    public static final Id<RestorationTrackingPayload> ID = new Id<>(RiversAndRoots.id("restoration_tracking"));

    public RestorationTrackingPayload {
        table = table.toImmutable();
        range = Math.clamp(range, 8, 300);
        status = Math.clamp(status, 0, 2);
        if (message.length() > 800) message = message.substring(0, 800);
    }

    public static final PacketCodec<RegistryByteBuf, RestorationTrackingPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeBlockPos(p.table);
                b.writeIdentifier(p.dimension);
                b.writeVarInt(p.range);
                b.writeByte(p.status);
                b.writeLong(p.revision);
                b.writeString(p.message, 800);
                b.writeBoolean(p.task != null);
                if (p.task != null) RestorationPayload.writeTask(b, p.task);
            },
            b -> new RestorationTrackingPayload(
                    b.readUuid(),
                    b.readBlockPos(),
                    b.readIdentifier(),
                    b.readVarInt(),
                    b.readUnsignedByte(),
                    b.readLong(),
                    b.readString(800),
                    b.readBoolean() ? RestorationPayload.readTask(b) : null));

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
