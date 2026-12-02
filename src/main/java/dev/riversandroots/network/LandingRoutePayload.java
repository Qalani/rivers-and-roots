package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

/** The open landing menu's destination name; the menu's own properties already carry its coordinates. */
public record LandingRoutePayload(int syncId, String destinationName) implements CustomPayload {
    public static final Id<LandingRoutePayload> ID = new Id<>(RiversAndRoots.id("landing_route"));
    public static final PacketCodec<RegistryByteBuf, LandingRoutePayload> CODEC = PacketCodec.of(
            (payload, buffer) -> {
                buffer.writeVarInt(payload.syncId);
                buffer.writeString(payload.destinationName, 120);
            },
            buffer -> new LandingRoutePayload(buffer.readVarInt(), buffer.readString(120)));

    public LandingRoutePayload {
        if (destinationName.length() > 120) destinationName = destinationName.substring(0, 120);
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
