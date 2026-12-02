package dev.riversandroots.fishery;

import java.util.List;
import java.util.Set;

/**
 * River-flavoured default names, so landings read as "Heron Wharf → Willow Quay" in the hub instead of two
 * identical "Delivery Landing" labels. A position picks the first choice; taken names are skipped.
 */
public final class LandingNames {
    static final List<String> PLACES = List.of(
            "Reedbank",
            "Willow",
            "Alder",
            "Heron",
            "Kingfisher",
            "Otter",
            "Mill",
            "Ferry",
            "Osier",
            "Sedge",
            "Bramble",
            "Hazel",
            "Birch",
            "Marsh",
            "Fen",
            "Brook",
            "Weir",
            "Ford",
            "Lily",
            "Iris",
            "Moss",
            "Pebble",
            "Mallard",
            "Dipper",
            "Wagtail",
            "Vole",
            "Beaver",
            "Salmon",
            "Trout",
            "Bream",
            "Rush",
            "Cress");
    static final List<String> KINDS = List.of("Landing", "Wharf", "Quay", "Staithe", "Jetty", "Moorings");

    /** Places and kinds both advance, so neighbours differ in both words; coprime with every list size. */
    private static final int STRIDE = 37;

    private LandingNames() {}

    public static int count() {
        return PLACES.size() * KINDS.size();
    }

    public static String name(int index) {
        int i = Math.floorMod(index, count());
        return PLACES.get(i % PLACES.size()) + " " + KINDS.get(i / PLACES.size());
    }

    /** The first free name for this seed. When every name is taken, a number keeps it unique. */
    public static String pick(long seed, Set<String> taken) {
        // Block positions keep X in the high bits; a full 64-bit mix lets every coordinate change the choice.
        long h = seed;
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        int start = Math.floorMod(h ^ (h >>> 33), count());
        for (int n = 0; n < count(); n++) {
            String candidate = name(start + n * STRIDE);
            if (!taken.contains(candidate)) return candidate;
        }
        String base = name(start);
        for (int suffix = 2; ; suffix++) if (!taken.contains(base + " " + suffix)) return base + " " + suffix;
    }
}
