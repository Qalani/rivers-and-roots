package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

/** Small, server-authored field notes; no client action is trusted by this channel. */
public record JournalPayload(String title, List<String> pages) implements CustomPayload {
    public static final Id<JournalPayload> ID = new Id<>(RiversAndRoots.id("journal"));
    public static final PacketCodec<RegistryByteBuf, JournalPayload> CODEC = PacketCodec.of(
            (payload, buf) -> {
                buf.writeString(payload.title, 128);
                buf.writeVarInt(payload.pages.size());
                for (String page : payload.pages) buf.writeString(page, 3000);
            },
            buf -> {
                String title = buf.readString(128);
                int count = buf.readVarInt();
                if (count < 1 || count > 32) throw new IllegalArgumentException("Invalid journal page count");
                List<String> pages = new ArrayList<>(count);
                for (int i = 0; i < count; i++) pages.add(buf.readString(3000));
                return new JournalPayload(title, pages);
            });

    public JournalPayload {
        title = title.length() > 128 ? title.substring(0, 128) : title;
        pages = pages.stream()
                .limit(32)
                .map(page -> page.length() > 3000 ? page.substring(0, 3000) : page)
                .toList();
        if (pages.isEmpty()) pages = List.of("No field notes yet.");
    }

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
