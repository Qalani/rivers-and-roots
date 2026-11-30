package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

/** Authoritative name confirmation; no block entity cargo is exposed to nearby clients. */
public record LandingNamePayload(int syncId, String name, boolean accepted, String message) implements CustomPayload {
    public static final Id<LandingNamePayload> ID = new Id<>(RiversAndRoots.id("landing_name"));
    public static final PacketCodec<RegistryByteBuf, LandingNamePayload> CODEC = PacketCodec.of(
            (payload, buffer) -> {
                buffer.writeVarInt(payload.syncId);
                buffer.writeString(payload.name, 120);
                buffer.writeBoolean(payload.accepted);
                buffer.writeString(payload.message, 256);
            },
            buffer -> new LandingNamePayload(
                    buffer.readVarInt(), buffer.readString(120), buffer.readBoolean(), buffer.readString(256)));

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
