package dev.riversandroots.restoration.core;

import net.minecraft.util.math.ChunkPos;

/** Habitat quality from 0 to 100. */
public interface HabitatScorer {
    int quality(HabitatSection section);

    /** Quality from evidence inside one chunk only, as uplift patches are scored. */
    int patchQuality(HabitatSection section, ChunkPos patch);

    HabitatForm dominantForm(HabitatSection section);
}
