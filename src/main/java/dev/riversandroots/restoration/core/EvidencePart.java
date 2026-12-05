package dev.riversandroots.restoration.core;

import java.util.List;
import net.minecraft.util.math.BlockPos;

/**
 * One physical piece of completed work: the measured position it is counted at, the groups it supplies (for kinds
 * that count variety) and the columns whose blocks actually supply it, which a receipt also records as paid.
 */
public interface EvidencePart {
    BlockPos pos();

    int groups();

    List<BlockPos> sources();
}
