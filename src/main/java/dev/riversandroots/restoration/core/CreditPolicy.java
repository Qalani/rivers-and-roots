package dev.riversandroots.restoration.core;

/**
 * How an ecosystem's quality uplift turns into Marks. Task Marks are fixed for every ecosystem
 * ({@link TaskKind#LOCAL_MARKS}, {@link TaskKind#WHOLE_HABITAT_MARKS}); these numbers are locked in code.
 *
 * @param unitsPerMark quality points times measured columns that earn one Mark
 * @param maxColumnsPerPatch the most measured columns one chunk patch can count
 * @param zeroPatchWhenColumnMissing when a registered column is no longer measured, score the whole patch 0
 *     (rivers) rather than counting only the missing columns as 0
 * @param columnsPerUnit block columns in one measured unit: 1 for a river water column, 2 for a woodland cell. A
 *     patch's measured count is its mask's columns divided by this.
 */
public record CreditPolicy(
        int unitsPerMark, int maxColumnsPerPatch, boolean zeroPatchWhenColumnMissing, int columnsPerUnit) {
    public CreditPolicy {
        if (unitsPerMark < 1
                || maxColumnsPerPatch < 1
                || maxColumnsPerPatch > 256
                || columnsPerUnit < 1
                || columnsPerUnit > 16
                || maxColumnsPerPatch * columnsPerUnit > 256)
            throw new IllegalArgumentException("Invalid credit policy");
    }

    /** A policy whose measured unit is one block column. */
    public CreditPolicy(int unitsPerMark, int maxColumnsPerPatch, boolean zeroPatchWhenColumnMissing) {
        this(unitsPerMark, maxColumnsPerPatch, zeroPatchWhenColumnMissing, 1);
    }

    /** Measured units in a fixed mask of {@code maskColumns} block columns. */
    public int units(int maskColumns) {
        return Math.max(0, maskColumns) / columnsPerUnit;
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
