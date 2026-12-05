package dev.riversandroots.restoration.core;

import java.util.List;

/** A plan assessed against one survey. */
public interface HabitatAssessment {
    int quality();

    String summary();

    List<? extends AssessedTask> tasks();

    boolean complete();
}
