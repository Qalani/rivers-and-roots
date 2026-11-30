package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

/** state: 0 Normal, 1 Thriving, 2 Sparse, 3 clear/unassessed. */
public record HabitatVisualPayload(BlockPos surface, int state, float score) implements CustomPayload {
    public static final Id<HabitatVisualPayload> ID = new Id<>(RiversAndRoots.id("habitat_visual"));
    public static final PacketCodec<RegistryByteBuf, HabitatVisualPayload> CODEC = PacketCodec.of(
            (payload, buf) -> {
                buf.writeBlockPos(payload.surface);
                buf.writeByte(payload.state);
                buf.writeFloat(payload.score);
            },
            buf -> new HabitatVisualPayload(buf.readBlockPos(), buf.readUnsignedByte(), buf.readFloat()));

    public HabitatVisualPayload {
        surface = surface.toImmutable();
        state = Math.clamp(state, 0, 3);
        score = Float.isFinite(score) ? Math.clamp(score, 0.0F, 1.0F) : 0.5F;
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
