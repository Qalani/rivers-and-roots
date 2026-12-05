package dev.riversandroots.restoration.core;

/** One measured column of habitat: the unit an ecosystem's uplift and receipts are counted in. */
public interface HabitatColumn extends Observed {
    HabitatForm form();

    /** The generated quality recorded for this column's chunk, or -1 when there is none. */
    int generatedBaselineQuality();

    /** How many columns the generated baseline measured in this column's chunk. */
    int generatedColumns();
}
