package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** Small, server-owned engineering annotations belonging to an already authorised survey session. */
public record BeaverSurveyPayload(UUID session, List<ColonyView> colonies) implements CustomPayload {
    public static final Id<BeaverSurveyPayload> ID = new Id<>(RiversAndRoots.id("beaver_survey"));

    public record ColonyView(
            BlockPos anchor,
            BlockPos lodge,
            String phase,
            String notice,
            int work,
            int water,
            List<BlockPos> pondOutline,
            List<BlockPos> dam) {
        public ColonyView {
            anchor = anchor.toImmutable();
            lodge = lodge.toImmutable();
            phase = bounded(phase, 40);
            notice = bounded(notice, 400);
            work = Math.clamp(work, 0, 100000);
            water = Math.clamp(water, 0, 100000);
            pondOutline =
                    pondOutline.stream().limit(2048).map(BlockPos::toImmutable).toList();
            dam = dam.stream().limit(256).map(BlockPos::toImmutable).toList();
        }
    }

    public BeaverSurveyPayload {
        colonies = List.copyOf(colonies.subList(0, Math.min(4, colonies.size())));
    }

    private static String bounded(String value, int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    private static int count(RegistryByteBuf b, int max) {
        int n = b.readVarInt();
        if (n < 0 || n > max) throw new IllegalArgumentException("Invalid beaver survey size");
        return n;
    }

    private static void positions(RegistryByteBuf b, List<BlockPos> values) {
        b.writeVarInt(values.size());
        for (BlockPos p : values) b.writeBlockPos(p);
    }

    private static List<BlockPos> positions(RegistryByteBuf b, int max) {
        List<BlockPos> values = new ArrayList<>();
        for (int n = count(b, max); n > 0; n--) values.add(b.readBlockPos());
        return values;
    }

    public static final PacketCodec<RegistryByteBuf, BeaverSurveyPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeVarInt(p.colonies.size());
                for (var c : p.colonies) {
                    b.writeBlockPos(c.anchor);
                    b.writeBlockPos(c.lodge);
                    b.writeString(c.phase, 40);
                    b.writeString(c.notice, 400);
                    b.writeVarInt(c.work);
                    b.writeVarInt(c.water);
                    positions(b, c.pondOutline);
                    positions(b, c.dam);
                }
            },
            b -> {
                UUID session = b.readUuid();
                List<ColonyView> colonies = new ArrayList<>();
                for (int n = count(b, 4); n > 0; n--)
                    colonies.add(new ColonyView(
                            b.readBlockPos(),
                            b.readBlockPos(),
                            b.readString(40),
                            b.readString(400),
                            b.readVarInt(),
                            b.readVarInt(),
                            positions(b, 2048),
                            positions(b, 256)));
                return new BeaverSurveyPayload(session, colonies);
            });

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    public static void send(ServerPlayerEntity player, RestorationPayload survey) {
        if (!ServerPlayNetworking.canSend(player, ID)) return;
        var world = player.getServerWorld();
        Set<UUID> ids = new LinkedHashSet<>();
        Set<UUID> checked = new HashSet<>();
        Set<Long> selectedColumns = new HashSet<>();
        for (BlockPos p : survey.water()) selectedColumns.add(ChunkPos.toLong(p.getX(), p.getZ()));
        UUID nearest = BeaverEngineering.colonyAt(world, survey.seed());
        if (nearest != null) {
            checked.add(nearest);
            if (intersects(world, nearest, selectedColumns)) ids.add(nearest);
        }
        for (int i = 0; i < survey.water().size() && ids.size() < 4; i += 16) {
            UUID id = BeaverEngineering.colonyAt(world, survey.water().get(i));
            if (id != null && checked.add(id) && intersects(world, id, selectedColumns)) ids.add(id);
        }
        List<ColonyView> views = new ArrayList<>();
        for (UUID id : ids) {
            var habitat = BeaverEngineering.habitat(world, id);
            if (habitat == null) continue;
            Map<Long, BlockPos> columns = new LinkedHashMap<>();
            for (BlockPos p : BeaverEngineering.pondFootprint(world, id))
                columns.merge(ChunkPos.toLong(p.getX(), p.getZ()), p, (a, b) -> a.getY() >= b.getY() ? a : b);
            List<BlockPos> outline = new ArrayList<>();
            for (BlockPos p : columns.values())
                if (!columns.containsKey(ChunkPos.toLong(p.getX() - 1, p.getZ()))
                        || !columns.containsKey(ChunkPos.toLong(p.getX() + 1, p.getZ()))
                        || !columns.containsKey(ChunkPos.toLong(p.getX(), p.getZ() - 1))
                        || !columns.containsKey(ChunkPos.toLong(p.getX(), p.getZ() + 1))) outline.add(p);
            BlockPos lodge = BeaverEngineering.plannedLodge(world, id);
            views.add(new ColonyView(
                    habitat.anchor(),
                    lodge == null ? habitat.anchor() : lodge,
                    habitat.phase(),
                    habitat.notice(),
                    habitat.remainingWork(),
                    habitat.addedWater(),
                    outline,
                    BeaverEngineering.damSites(world, id)));
        }
        ServerPlayNetworking.send(player, new BeaverSurveyPayload(survey.session(), views));
    }

    private static boolean intersects(net.minecraft.server.world.ServerWorld world, UUID id, Set<Long> selected) {
        BlockPos anchor = BeaverEngineering.anchor(world, id);
        if (anchor != null && selected.contains(ChunkPos.toLong(anchor.getX(), anchor.getZ()))) return true;
        for (BlockPos p : BeaverEngineering.damSites(world, id))
            if (selected.contains(ChunkPos.toLong(p.getX(), p.getZ()))) return true;
        for (BlockPos p : BeaverEngineering.pondFootprint(world, id))
            if (selected.contains(ChunkPos.toLong(p.getX(), p.getZ()))) return true;
        return false;
    }
}
