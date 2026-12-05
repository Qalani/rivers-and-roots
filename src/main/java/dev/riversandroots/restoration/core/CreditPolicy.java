package dev.riversandroots.restoration.core;

/**
 * How an ecosystem's quality uplift turns into Marks. Task Marks are fixed for every ecosystem
 * ({@link TaskKind#LOCAL_MARKS}, {@link TaskKind#WHOLE_HABITAT_MARKS}); these numbers are locked in code.
 *
 * @param unitsPerMark quality points times measured columns that earn one Mark
 * @param maxColumnsPerPatch the most measured columns one chunk patch can count
 * @param zeroPatchWhenColumnMissing when a registered column is no longer measured, score the whole patch 0
 *     (rivers) rather than counting only the missing columns as 0
 */
public record CreditPolicy(int unitsPerMark, int maxColumnsPerPatch, boolean zeroPatchWhenColumnMissing) {
    public CreditPolicy {
        if (unitsPerMark < 1 || maxColumnsPerPatch < 1 || maxColumnsPerPatch > 256)
            throw new IllegalArgumentException("Invalid credit policy");
    }

    public int maxRemainder() {
        return unitsPerMark - 1;
    }

    /** Current quality of a patch whose fixed mask has {@code registered} columns, {@code present} still measured. */
    public int currentQuality(int quality, int present, int registered) {
        if (present == registered) return quality;
        if (zeroPatchWhenColumnMissing || registered <= 0) return 0;
        return (int) Math.round(quality * (double) Math.min(present, registered) / registered);
    }
}
