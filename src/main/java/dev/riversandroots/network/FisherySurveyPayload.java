package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.fishery.FisheryManager;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;

/** Read-only, bounded view of the same scanner patches used by real fishing trips. */
public record FisherySurveyPayload(
        UUID session, long revision, int range, int stations, int scanners, String notice, List<PatchView> patches)
        implements CustomPayload {
    public static final int MAX_PATCHES = 32;
    public static final Id<FisherySurveyPayload> ID = new Id<>(RiversAndRoots.id("fishery_survey"));

    public record PatchView(BlockPos station, BlockPos pos, int score, int radius, int multiplierPermille) {
        public PatchView {
            station = station.toImmutable();
            pos = pos.toImmutable();
            score = Math.clamp(score, 0, 100);
            radius = Math.clamp(radius, 2, 5);
            multiplierPermille = Math.clamp(multiplierPermille, 1250, 1500);
        }
    }

    public FisherySurveyPayload {
        range = Math.clamp(range, 8, 300);
        stations = Math.clamp(stations, 0, 512);
        scanners = Math.clamp(scanners, 0, stations);
        notice = notice.substring(0, Math.min(800, notice.length()));
        patches = List.copyOf(patches.subList(0, Math.min(MAX_PATCHES, patches.size())));
    }

    public static FisherySurveyPayload snapshot(UUID session, RiverSurveyTableBlockEntity table) {
        var world = table.getWorld();
        var areas = world instanceof net.minecraft.server.world.ServerWorld server
                ? FisheryManager.surveyPatches(server, table)
                : new FisheryManager.SurveyPatches(0, 0, List.of());
        String notice = table.scanning()
                ? "Updating this river's survey. Scanner patches will follow the assessed reach."
                : areas.stations() == 0
                        ? "Bind a Sustainable Fishery to this table and add a Fish Scanner Roof to chart abundant patches."
                        : areas.scanners() == 0
                                ? "Add a Fish Scanner Roof to a linked fishery to reveal its fishing patches."
                                : areas.patches().isEmpty()
                                        ? "The linked scanner is charting safe, connected water. Check the fishery's status if no patches appear."
                                        : "These are the scanner patches used by your boats. Abundance is estimated from river habitat; fish mobs are not counted.";
        return new FisherySurveyPayload(
                session,
                table.revision(),
                table.selectedRange(),
                areas.stations(),
                areas.scanners(),
                notice,
                areas.patches().stream()
                        .map(p -> new PatchView(
                                p.station(),
                                p.patch().pos(),
                                p.patch().score(),
                                p.patch().radius(),
                                p.patch().multiplierPermille()))
                        .toList());
    }

    public static void send(ServerPlayerEntity player, UUID session, RiverSurveyTableBlockEntity table) {
        if (ServerPlayNetworking.canSend(player, ID)) ServerPlayNetworking.send(player, snapshot(session, table));
    }

    private static int bounded(RegistryByteBuf buffer, int maximum) {
        int value = buffer.readVarInt();
        if (value < 0 || value > maximum) throw new IllegalArgumentException("Invalid fishery survey count");
        return value;
    }

    public static final PacketCodec<RegistryByteBuf, FisherySurveyPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeLong(p.revision);
                b.writeVarInt(p.range);
                b.writeVarInt(p.stations);
                b.writeVarInt(p.scanners);
                b.writeString(p.notice, 800);
                b.writeVarInt(p.patches.size());
                for (PatchView patch : p.patches) {
                    b.writeBlockPos(patch.station);
                    b.writeBlockPos(patch.pos);
                    b.writeVarInt(patch.score);
                    b.writeVarInt(patch.radius);
                    b.writeVarInt(patch.multiplierPermille);
                }
            },
            b -> {
                UUID session = b.readUuid();
                long revision = b.readLong();
                int range = bounded(b, 300);
                int stations = bounded(b, 512), scanners = bounded(b, 512);
                if (range < 8 || scanners > stations)
                    throw new IllegalArgumentException("Invalid fishery survey scope");
                String notice = b.readString(800);
                List<PatchView> patches = new ArrayList<>();
                for (int n = bounded(b, MAX_PATCHES); n > 0; n--) {
                    BlockPos station = b.readBlockPos(), pos = b.readBlockPos();
                    int score = bounded(b, 100), radius = bounded(b, 5), bonus = bounded(b, 1500);
                    if (radius < 2 || bonus < 1250) throw new IllegalArgumentException("Invalid fishery patch");
                    patches.add(new PatchView(station, pos, score, radius, bonus));
                }
                return new FisherySurveyPayload(session, revision, range, stations, scanners, notice, patches);
            });

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
