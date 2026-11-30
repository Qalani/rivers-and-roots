package dev.riversandroots.fishery;

import net.minecraft.text.Text;
import net.minecraft.util.math.random.Random;

/** A tendency, not a fixed script: every personality can still use every social gesture. */
public enum FisheryCrewPersonality {
    SHY(0, "shy", "Shy greeter", new int[] {5, 7, 11, 1, 2, 1, 3, 1}, 5, 700, 0),
    SHOW_OFF(1, "show_off", "Show-off", new int[] {6, 3, 2, 9, 3, 2, 1, 10}, 3, 360, 1),
    GRUMBLER(2, "grumbler", "Grumbler", new int[] {2, 2, 4, 1, 4, 10, 9, 2}, 4, 540, 2),
    STORYTELLER(3, "storyteller", "Storyteller", new int[] {7, 2, 3, 4, 13, 4, 2, 5}, 3, 440, 3);

    private static final FisheryCrewPersonality[] VALUES = values();
    private final int id, noticeChance, cooldown, favouriteVariant;
    private final String key, label;
    private final int[] weights;

    FisheryCrewPersonality(
            int id, String key, String label, int[] weights, int noticeChance, int cooldown, int favouriteVariant) {
        this.id = id;
        this.key = key;
        this.label = label;
        this.weights = weights;
        this.noticeChance = noticeChance;
        this.cooldown = cooldown;
        this.favouriteVariant = favouriteVariant;
    }

    public int id() {
        return id;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public Text description() {
        return Text.translatable("crew.riversandroots.personality." + key);
    }

    public static FisheryCrewPersonality byId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : SHY;
    }

    static FisheryCrewPersonality byKey(String key, FisheryCrewPersonality fallback) {
        for (var value : VALUES) if (value.key.equals(key)) return value;
        return fallback;
    }

    /** Called only on the existing staggered decision ticks, never on animation ticks. */
    boolean noticesSomeone(Random random, boolean dockhand) {
        return random.nextInt(dockhand ? Math.max(2, noticeChance - 1) : noticeChance) == 0;
    }

    int socialCooldown(Random random) {
        return cooldown + random.nextInt(361);
    }

    public int chooseSocial(Random random, boolean hasCatch) {
        int total = 0;
        for (int i = 0; i < weights.length; i++) total += weight(i, hasCatch);
        int choice = random.nextInt(total);
        for (int i = 0; i < weights.length; i++) {
            choice -= weight(i, hasCatch);
            if (choice < 0) return i + FisherySocialState.WAVE;
        }
        return FisherySocialState.NOD;
    }

    private int weight(int index, boolean hasCatch) {
        // An empty-handed show-off can celebrate, but cannot present an imaginary catch.
        return index == FisherySocialState.SHOW_CATCH - 1 && !hasCatch ? 0 : weights[index];
    }

    int chooseGreeting(Random random) {
        int wave = weights[0], tip = weights[1], nod = weights[2];
        int choice = random.nextInt(wave + tip + nod);
        return choice < wave
                ? FisherySocialState.WAVE
                : choice < wave + tip ? FisherySocialState.HAT_TIP : FisherySocialState.NOD;
    }

    int chooseVariant(Random random) {
        int choice = random.nextInt(8);
        return choice < 5 ? favouriteVariant : (favouriteVariant + choice - 4) & 3;
    }

    int replyVariant(Random random, int otherVariant) {
        int chosen = chooseVariant(random);
        return chosen == otherVariant ? (chosen + 1 + random.nextInt(3)) & 3 : chosen;
    }
}
