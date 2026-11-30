package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

/** Bounded, read-only beaver site recommendations for an authorised live river survey. */
public record BeaverSitesPayload(
        UUID session, long revision, int range, int status, int checked, int total, String notice, List<Site> sites)
        implements CustomPayload {
    public static final int WAITING = 0, SCANNING = 1, COMPLETE = 2, UNAVAILABLE = 3;
    public static final int SUITABLE = 0, NEEDS_RESTORATION = 1, UNSUITABLE = 2, UNEXPLORED = 3;
    /** Wire value retained for callers compiled against the old tree-specific label. */
    @Deprecated
    public static final int NEEDS_TREES = NEEDS_RESTORATION;

    public static final int MAX_SITES = 8, MAX_ASSESSED = 192, MAX_OUTLINE = 512, MAX_DAM = 128, MAX_WORK_OUTLINE = 256;
    public static final Id<BeaverSitesPayload> ID = new Id<>(RiversAndRoots.id("beaver_sites"));

    public record Site(
            BlockPos forage,
            BlockPos anchor,
            BlockPos lodge,
            int suitability,
            int poolCells,
            int work,
            String reason,
            List<BlockPos> pondOutline,
            List<BlockPos> dam,
            int bankWork,
            int clearWork,
            int excavateWork,
            List<BlockPos> workOutline) {
        public Site {
            forage = forage.toImmutable();
            anchor = anchor.toImmutable();
            lodge = lodge.toImmutable();
            suitability = Math.clamp(suitability, SUITABLE, UNEXPLORED);
            poolCells = Math.clamp(poolCells, 0, 100000);
            work = Math.clamp(work, 0, 100000);
            reason = bounded(reason, 400);
            pondOutline = copy(pondOutline, MAX_OUTLINE);
            dam = copy(dam, MAX_DAM);
            bankWork = Math.clamp(bankWork, 0, 100000);
            clearWork = Math.clamp(clearWork, 0, 100000);
            excavateWork = Math.clamp(excavateWork, 0, 100000);
            workOutline = copy(workOutline, MAX_WORK_OUTLINE);
        }

        public Site(
                BlockPos forage,
                BlockPos anchor,
                BlockPos lodge,
                int suitability,
                int poolCells,
                int work,
                String reason,
                List<BlockPos> pondOutline,
                List<BlockPos> dam) {
            this(forage, anchor, lodge, suitability, poolCells, work, reason, pondOutline, dam, 0, 0, 0, List.of());
        }

        public int earthworks() {
            return bankWork + clearWork + excavateWork;
        }
    }

    public BeaverSitesPayload {
        range = Math.clamp(range, 8, 300);
        status = Math.clamp(status, WAITING, UNAVAILABLE);
        total = Math.clamp(total, 0, MAX_ASSESSED);
        checked = Math.clamp(checked, 0, total);
        notice = bounded(notice, 800);
        sites = List.copyOf(sites.subList(0, Math.min(MAX_SITES, sites.size())));
    }

    private static String bounded(String text, int maximum) {
        return text.length() <= maximum ? text : text.substring(0, maximum);
    }

    private static List<BlockPos> copy(List<BlockPos> positions, int maximum) {
        return positions.stream().limit(maximum).map(BlockPos::toImmutable).toList();
    }

    private static int count(RegistryByteBuf buffer, int maximum) {
        int value = buffer.readVarInt();
        if (value < 0 || value > maximum) throw new IllegalArgumentException("Invalid beaver site count");
        return value;
    }

    private static int enumeration(RegistryByteBuf buffer, int maximum) {
        int value = buffer.readUnsignedByte();
        if (value > maximum) throw new IllegalArgumentException("Invalid beaver site status");
        return value;
    }

    private static void positions(RegistryByteBuf buffer, List<BlockPos> values) {
        buffer.writeVarInt(values.size());
        for (BlockPos pos : values) buffer.writeBlockPos(pos);
    }

    private static List<BlockPos> positions(RegistryByteBuf buffer, int maximum) {
        List<BlockPos> values = new ArrayList<>();
        for (int n = count(buffer, maximum); n > 0; n--) values.add(buffer.readBlockPos());
        return values;
    }

    public static final PacketCodec<RegistryByteBuf, BeaverSitesPayload> CODEC = PacketCodec.of(
            (payload, buffer) -> {
                buffer.writeUuid(payload.session);
                buffer.writeLong(payload.revision);
                buffer.writeVarInt(payload.range);
                buffer.writeByte(payload.status);
                buffer.writeVarInt(payload.checked);
                buffer.writeVarInt(payload.total);
                buffer.writeString(payload.notice, 800);
                buffer.writeVarInt(payload.sites.size());
                for (Site site : payload.sites) {
                    buffer.writeBlockPos(site.forage);
                    buffer.writeBlockPos(site.anchor);
                    buffer.writeBlockPos(site.lodge);
                    buffer.writeByte(site.suitability);
                    buffer.writeVarInt(site.poolCells);
                    buffer.writeVarInt(site.work);
                    buffer.writeString(site.reason, 400);
                    positions(buffer, site.pondOutline);
                    positions(buffer, site.dam);
                    buffer.writeVarInt(site.bankWork);
                    buffer.writeVarInt(site.clearWork);
                    buffer.writeVarInt(site.excavateWork);
                    positions(buffer, site.workOutline);
                }
            },
            buffer -> {
                UUID session = buffer.readUuid();
                long revision = buffer.readLong();
                int range = count(buffer, 300);
                if (range < 8) throw new IllegalArgumentException("Invalid beaver site range");
                int status = enumeration(buffer, UNAVAILABLE),
                        checked = count(buffer, MAX_ASSESSED),
                        total = count(buffer, MAX_ASSESSED);
                if (checked > total) throw new IllegalArgumentException("Invalid beaver site progress");
                String notice = buffer.readString(800);
                List<Site> sites = new ArrayList<>();
                for (int n = count(buffer, MAX_SITES); n > 0; n--)
                    sites.add(new Site(
                            buffer.readBlockPos(),
                            buffer.readBlockPos(),
                            buffer.readBlockPos(),
                            enumeration(buffer, UNEXPLORED),
                            count(buffer, 100000),
                            count(buffer, 100000),
                            buffer.readString(400),
                            positions(buffer, MAX_OUTLINE),
                            positions(buffer, MAX_DAM),
                            count(buffer, 100000),
                            count(buffer, 100000),
                            count(buffer, 100000),
                            positions(buffer, MAX_WORK_OUTLINE)));
                return new BeaverSitesPayload(session, revision, range, status, checked, total, notice, sites);
            });

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
