package dev.riversandroots.fishery;

import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.text.Text;

/** Two tracked fields per worker; no global identity registry, searches or per-tick randomness. */
final class FisheryCrewIdentity {
    private static final String NBT_KEY = "RiverkeeperCrew";
    private static final int[] ACCENTS = {0x597D68, 0xB88748, 0x627B94, 0x9F6660, 0xA8986A, 0x7A6A8A};
    private static final String[][] NICKNAMES = {
        {"Pip", "Minnow", "Moss", "Fern", "Willow", "Wisp", "Dewdrop", "Pebble", "Sedge", "Thimble", "Mallow", "Reed"},
        {
            "Skipper",
            "Lucky",
            "Copper",
            "Topsail",
            "Dandy",
            "Captain Sprat",
            "Flash",
            "Goldfin",
            "Breezy",
            "Buttons",
            "Spark",
            "Ace"
        },
        {
            "Grumble",
            "Rusty",
            "Old Boots",
            "Bracken",
            "Barnacle",
            "Gravel",
            "Nettle",
            "Tug",
            "Bramble",
            "Cricket",
            "Scruff",
            "Stump"
        },
        {
            "Tansy",
            "Bubbles",
            "Ramble",
            "Wren",
            "Ripple",
            "Chatter",
            "Puddle",
            "Whistle",
            "Bramble Bill",
            "Sailor Sage",
            "Tale",
            "Clover"
        }
    };

    record Keys(TrackedData<Integer> profile, TrackedData<String> nickname) {
        void initialize(DataTracker.Builder builder) {
            builder.add(profile, -1);
            builder.add(nickname, "");
        }
    }

    static Keys register(Class<? extends Entity> type) {
        return new Keys(
                DataTracker.registerData(type, TrackedDataHandlerRegistry.INTEGER),
                DataTracker.registerData(type, TrackedDataHandlerRegistry.STRING));
    }

    private final Entity owner;
    private final Keys keys;

    FisheryCrewIdentity(Entity owner, Keys keys) {
        this.owner = owner;
        this.keys = keys;
    }

    private DataTracker tracker() {
        return owner.getDataTracker();
    }

    void ensure() {
        if (!owner.getWorld().isClient && tracker().get(keys.profile()) < 0) apply(defaults(owner.getUuid()));
    }

    FisheryCrewPersonality personality() {
        ensure();
        return FisheryCrewPersonality.byId(Math.max(0, tracker().get(keys.profile())) & 3);
    }

    int outfitVariant() {
        ensure();
        return (Math.max(0, tracker().get(keys.profile())) >>> 2) & 3;
    }

    int accentColor() {
        ensure();
        return ACCENTS[Math.clamp(Math.max(0, tracker().get(keys.profile())) >>> 4, 0, ACCENTS.length - 1)];
    }

    String nickname() {
        ensure();
        String name = tracker().get(keys.nickname());
        return name.isEmpty() ? "Riverkeeper" : name;
    }

    Text description() {
        return Text.translatable(
                "crew.riversandroots.identity", nickname(), personality().description());
    }

    private record Profile(FisheryCrewPersonality personality, int outfit, int accent, String nickname) {}

    private static Profile defaults(UUID id) {
        // A separate stable source avoids changing trip, collision or catch randomness for old worlds.
        long seed =
                id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 27) ^ 0x5269766572437265L;
        java.util.Random random = new java.util.Random(seed);
        var personality = FisheryCrewPersonality.byId(random.nextInt(4));
        int outfit = random.nextInt(4), accent = random.nextInt(ACCENTS.length);
        String[] names = NICKNAMES[personality.id()];
        return new Profile(personality, outfit, accent, names[random.nextInt(names.length)]);
    }

    private void apply(Profile value) {
        tracker().set(keys.profile(), value.personality().id() | (value.outfit() << 2) | (value.accent() << 4));
        tracker().set(keys.nickname(), value.nickname());
    }

    void write(NbtCompound root) {
        ensure();
        NbtCompound nbt = new NbtCompound();
        nbt.putInt("Version", 1);
        nbt.putString("Personality", personality().key());
        nbt.putString("Nickname", nickname());
        nbt.putInt("Outfit", outfitVariant());
        nbt.putInt("Accent", Math.clamp(tracker().get(keys.profile()) >>> 4, 0, ACCENTS.length - 1));
        root.put(NBT_KEY, nbt);
    }

    void read(NbtCompound root) {
        if (owner.getWorld().isClient) return;
        Profile fallback = defaults(owner.getUuid());
        if (!root.contains(NBT_KEY, NbtElement.COMPOUND_TYPE)) {
            apply(fallback);
            return;
        }
        NbtCompound nbt = root.getCompound(NBT_KEY);
        var personality = FisheryCrewPersonality.byKey(nbt.getString("Personality"), fallback.personality());
        int outfit = boundedInt(nbt, "Outfit", 4, fallback.outfit());
        int accent = boundedInt(nbt, "Accent", ACCENTS.length, fallback.accent());
        String name = cleanNickname(nbt.getString("Nickname"));
        apply(new Profile(personality, outfit, accent, name.isEmpty() ? fallback.nickname() : name));
    }

    private static int boundedInt(NbtCompound nbt, String key, int limit, int fallback) {
        int value = nbt.getInt(key);
        return nbt.contains(key, NbtElement.NUMBER_TYPE) && value >= 0 && value < limit ? value : fallback;
    }

    private static String cleanNickname(String value) {
        StringBuilder out = new StringBuilder();
        value.codePoints()
                .limit(96)
                .filter(c -> Character.isLetterOrDigit(c) || c == ' ' || c == '\'' || c == '-' || c == '.')
                .limit(32)
                .forEach(out::appendCodePoint);
        return out.toString().strip();
    }
}
