package dev.riversandroots.restoration.core;

/** A resumable, bounded survey. It never loads chunks or adds chunk tickets. */
public interface HabitatScanner {
    /** Does at most about {@code budget} units of work and returns the work used. */
    int step(int budget);

    boolean isDone();

    HabitatSection result();

    String phaseName();
}
