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
        @Nullable RestorationPayload.TaskView task,
        String ecosystem,
        int outlineColour)
        implements CustomPayload {
    public static final int ACTIVE = 0, SCANNING = 1, CLEARED = 2;
    public static final Id<RestorationTrackingPayload> ID = new Id<>(RiversAndRoots.id("restoration_tracking_v2"));

    public RestorationTrackingPayload {
        table = table.toImmutable();
        range = Math.clamp(range, 8, 300);
        status = Math.clamp(status, 0, 2);
        if (message.length() > 800) message = message.substring(0, 800);
        if (ecosystem.length() > 32) ecosystem = ecosystem.substring(0, 32);
    }

    /** A river update. */
    public RestorationTrackingPayload(
            UUID session,
            BlockPos table,
            Identifier dimension,
            int range,
            int status,
            long revision,
            String message,
            @Nullable RestorationPayload.TaskView task) {
        this(
                session,
                table,
                dimension,
                range,
                status,
                revision,
                message,
                task,
                "river",
                RestorationPayload.RIVER_OUTLINE);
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
                b.writeString(p.ecosystem, 32);
                b.writeInt(p.outlineColour);
            },
            b -> new RestorationTrackingPayload(
                    b.readUuid(),
                    b.readBlockPos(),
                    b.readIdentifier(),
                    b.readVarInt(),
                    b.readUnsignedByte(),
                    b.readLong(),
                    b.readString(800),
                    b.readBoolean() ? RestorationPayload.readTask(b) : null,
                    b.readString(32),
                    b.readInt()));

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
