package dev.riversandroots.restoration.core;

import java.util.List;
import net.minecraft.util.math.BlockPos;

/** One measured column of habitat: the unit an ecosystem's uplift and receipts are counted in. */
public interface HabitatColumn extends Observed {
    HabitatForm form();

    /** The generated quality recorded for this column's chunk, or -1 when there is none. */
    int generatedBaselineQuality();

    /** How many columns the generated baseline measured in this column's chunk. */
    int generatedColumns();

    /**
     * The block columns this unit stands for. A river column is one block column; a woodland cell is two. Uplift
     * masks record every covered column, so no column can be registered by two ecosystems.
     */
    default List<BlockPos> columnsCovered() {
        return List.of(pos());
    }
}
