package dev.riversandroots.fishery;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Typed search for the Transport Hub's stop pickers. Every typed word must match the stop's label or its keywords;
 * whole-word name matches rank first, then name prefixes, then anywhere in the name, then keyword-only matches.
 */
public final class TransportStopSearch {
    private TransportStopSearch() {}

    /** Skiffs sail only between Delivery Landings and wagons drive only between Wagon Depots. */
    public static boolean sameKind(boolean sourceLand, boolean targetLand) {
        return sourceLand == targetLand;
    }

    /** Lower is better; -1 when any typed word is missing. An empty query matches everything equally. */
    public static int score(String query, String label, String keywords) {
        String typed = normalize(query);
        if (typed.isEmpty()) return 0;
        String name = normalize(label);
        List<String> names = List.of(name.split(" "));
        List<String> keys = List.of(normalize(keywords).split(" "));
        int score = 0;
        for (String word : typed.split(" ")) {
            if (names.contains(word)) continue;
            if (names.stream().anyMatch(n -> n.startsWith(word))) score += 1;
            else if (name.contains(word)) score += 2;
            // Keywords match from the start of a word, so "linked" does not also find "unlinked" stops.
            else if (keys.stream().anyMatch(k -> k.startsWith(word))) score += 3;
            else return -1;
        }
        return score;
    }

    /** The matching items, best first; equally good matches keep their given order. */
    public static <T> List<T> filter(
            List<T> items, String query, Function<T, String> label, Function<T, String> keywords) {
        record Scored<T>(T item, int score, int order) {}
        List<Scored<T>> found = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            T item = items.get(i);
            int score = score(query, label.apply(item), keywords.apply(item));
            if (score >= 0) found.add(new Scored<>(item, score, i));
        }
        found.sort(Comparator.<Scored<T>>comparingInt(Scored::score).thenComparingInt(Scored::order));
        return found.stream().map(Scored::item).toList();
    }

    /** Lower case, accents removed, punctuation as spaces: "Héron's Wharf" and "herons wharf" both match. */
    static String normalize(String text) {
        if (text == null) return "";
        String plain = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace("'", "")
                .replace("’", "")
                .toLowerCase(Locale.ROOT);
        return plain.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
}
