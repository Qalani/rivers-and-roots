package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.ecology.RiverHealthField;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Complete nearby field, including an empty field to remove stale effects. Never contains terrain. */
public record RiverHealthPayload(Identifier dimension, BlockPos origin, List<HabitatVisualPayload> patches)
        implements CustomPayload {
    public static final Id<RiverHealthPayload> ID = new Id<>(RiversAndRoots.id("river_health"));
    public static final PacketCodec<RegistryByteBuf, RiverHealthPayload> CODEC = PacketCodec.of(
            (payload, buf) -> {
                buf.writeIdentifier(payload.dimension);
                buf.writeBlockPos(payload.origin);
                buf.writeVarInt(payload.patches.size());
                for (var patch : payload.patches) HabitatVisualPayload.CODEC.encode(buf, patch);
            },
            buf -> {
                Identifier dimension = buf.readIdentifier();
                BlockPos origin = buf.readBlockPos();
                int count = buf.readVarInt();
                if (count < 0 || count > RiverHealthField.MAX_PATCHES)
                    throw new IllegalArgumentException("Oversized river health field");
                List<HabitatVisualPayload> patches = new ArrayList<>(count);
                for (int n = 0; n < count; n++) patches.add(HabitatVisualPayload.CODEC.decode(buf));
                return new RiverHealthPayload(dimension, origin, patches);
            });

    public RiverHealthPayload {
        origin = origin.toImmutable();
        if (patches.size() > RiverHealthField.MAX_PATCHES)
            throw new IllegalArgumentException("Oversized river health field");
        var unique = new LinkedHashMap<Long, HabitatVisualPayload>();
        for (var patch : patches) {
            int x = patch.surface().getX() >> 4, z = patch.surface().getZ() >> 4;
            if (patch.state() == 3
                    || Math.abs((long) x - (origin.getX() >> 4)) > 2
                    || Math.abs((long) z - (origin.getZ() >> 4)) > 2) continue;
            unique.put(RiverHealthField.key(x, z), patch);
        }
        patches = List.copyOf(unique.values());
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
