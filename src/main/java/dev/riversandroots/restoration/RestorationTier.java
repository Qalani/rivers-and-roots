package dev.riversandroots.restoration;

import dev.riversandroots.restoration.survey.RiverSection;
import java.util.Locale;

/** Player-selected reach sizes; reward eligibility uses measured terrain, not the selection alone. */
public enum RestorationTier {
    SMALL("Small", 50, 5, 8192, 20, 40, 1),
    MEDIUM("Medium", 100, 8, 24576, 70, 160, 2),
    LARGE("Large", 175, 12, 49152, 130, 350, 3),
    HUGE("Huge", 300, 16, 98304, 230, 700, 4);

    private final String displayName;
    private final int range, goalBudget, maxWaterCells, minSpan, minWater, rewardScale;

    RestorationTier(String name, int range, int goals, int cap, int span, int water, int rewardScale) {
        this.displayName = name;
        this.range = range;
        this.goalBudget = goals;
        this.maxWaterCells = cap;
        this.minSpan = span;
        this.minWater = water;
        this.rewardScale = rewardScale;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String displayName() {
        return displayName;
    }

    public int range() {
        return range;
    }

    public int goalBudget() {
        return goalBudget;
    }

    public int maxWaterCells() {
        return maxWaterCells;
    }

    public int minSpan() {
        return minSpan;
    }

    public int minWater() {
        return minWater;
    }

    public int rewardScale() {
        return rewardScale;
    }

    public static RestorationTier fromRange(int range) {
        for (var tier : values()) if (range <= tier.range) return tier;
        return HUGE;
    }

    public static RestorationTier fromId(int id) {
        return values()[Math.clamp(id, 0, values().length - 1)];
    }

    public static RestorationTier fromId(String id) {
        for (var tier : values()) if (tier.id().equals(id)) return tier;
        return SMALL;
    }

    public Eligibility eligibility(RiverSection section) {
        int span = section.maxPathDistance(), water = section.water().size();
        boolean eligible = span >= minSpan && water >= minWater && !section.capacityLimited();
        String message = section.capacityLimited()
                ? "This survey reached its explicit safety capacity; choose a narrower reach or a smaller tier."
                : eligible
                        ? displayName + " reach measured: " + span + " water steps and " + water + " water columns."
                        : displayName + " needs at least " + minSpan + " measured water steps and " + minWater
                                + " connected water columns. Current: " + span + " / " + water
                                + ". Explore the missing reach or select a smaller tier.";
        return new Eligibility(eligible, message, span, water, minSpan, minWater);
    }

    public record Eligibility(
            boolean eligible, String message, int span, int waterCells, int requiredSpan, int requiredWaterCells) {}
}
