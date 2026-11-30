package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

/** A rename can address only the player's currently open landing menu. */
public record RenameLandingPayload(int syncId, String name) implements CustomPayload {
    public static final int MAX_NAME_LENGTH = 48;
    public static final Id<RenameLandingPayload> ID = new Id<>(RiversAndRoots.id("rename_landing"));
    public static final PacketCodec<RegistryByteBuf, RenameLandingPayload> CODEC = PacketCodec.of(
            (payload, buffer) -> {
                buffer.writeVarInt(payload.syncId);
                buffer.writeString(payload.name, MAX_NAME_LENGTH);
            },
            buffer -> new RenameLandingPayload(buffer.readVarInt(), buffer.readString(MAX_NAME_LENGTH)));

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
