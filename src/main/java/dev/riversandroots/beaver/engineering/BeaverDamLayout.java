package dev.riversandroots.beaver.engineering;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** One bounded, continuous swimming opening through an otherwise solid dam. */
public final class BeaverDamLayout {
    public static final int MAX_DEPTH = 10;
    public static final int LEFT = 1, RIGHT = 2, BOTTOM = 4, TOP = 8;

    private BeaverDamLayout() {}

    /** The supplied cell check includes the two mouths, not just the dam's three layers. */
    @FunctionalInterface
    public interface PassageCell {
        boolean open(int across, int along, int y);
    }

    public record Aperture(int left, int bottom, int width, int height) {
        public boolean contains(int across, int y) {
            return across >= left && across < left + width && y >= bottom && y < bottom + height;
        }

        /** Internal edges remain completely unframed, including the central cells of a 3x2 opening. */
        public int rim(int across, int y) {
            if (!contains(across, y)) return 0;
            return (across == left ? LEFT : 0)
                    | (across == left + width - 1 ? RIGHT : 0)
                    | (y == bottom ? BOTTOM : 0)
                    | (y == bottom + height - 1 ? TOP : 0);
        }
    }

    /**
     * Up to five blocks of span uses 2x1; six to nine uses 2x2; wider dams use 3x2.
     * A genuinely shallow channel falls back to 2x1. All five tunnel columns must
     * be wet and unobstructed, so a hole cannot terminate in its own bank or river bed.
     */
    public static @Nullable Aperture select(int minAcross, int maxAcross, int waterY, PassageCell cells) {
        return selectTunnel(minAcross, maxAcross, waterY, -2, 2, cells);
    }

    /** The same perimeter geometry also spans a thicker graded retaining shoulder. */
    public static @Nullable Aperture selectTunnel(
            int minAcross, int maxAcross, int waterY, int firstAlong, int lastAlong, PassageCell cells) {
        long extent = (long) maxAcross - minAcross + 1;
        if (extent < 2
                || extent > 31
                || minAcross < -31
                || maxAcross > 31
                || firstAlong > lastAlong
                || firstAlong < -2
                || lastAlong > 12) return null;
        int span = (int) extent;
        int[][] sizes = span >= 10
                ? new int[][] {{3, 2}, {2, 2}, {2, 1}}
                : span >= 6 ? new int[][] {{2, 2}, {2, 1}} : new int[][] {{2, 1}};
        for (int[] size : sizes) {
            Aperture best = null;
            int bestScore = Integer.MAX_VALUE;
            for (int top = waterY; top >= waterY - MAX_DEPTH + size[1]; top--) {
                int bottom = top - size[1] + 1;
                for (int left = minAcross; left + size[0] - 1 <= maxAcross; left++) {
                    int score = (waterY - top) * 100 + Math.abs(2 * left + size[0] - 1);
                    if (score >= bestScore || !clear(cells, left, bottom, size[0], size[1], firstAlong, lastAlong))
                        continue;
                    best = new Aperture(left, bottom, size[0], size[1]);
                    bestScore = score;
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean clear(
            PassageCell cells, int left, int bottom, int width, int height, int firstAlong, int lastAlong) {
        for (int across = left; across < left + width; across++)
            for (int along = firstAlong; along <= lastAlong; along++)
                for (int y = bottom; y < bottom + height; y++) if (!cells.open(across, along, y)) return false;
        return true;
    }

    public static BlockState solidState(boolean waterlogged) {
        return BeaverStructures.DAM
                .getDefaultState()
                .with(BeaverDamBlock.SOLID, true)
                .with(BeaverDamBlock.WATERLOGGED, waterlogged);
    }

    public static BlockState solidState(boolean waterlogged, Direction facing, boolean border) {
        return solidState(waterlogged).with(BeaverDamBlock.FACING, facing).with(BeaverDamBlock.BORDER, border);
    }

    public static boolean besideOpening(Aperture aperture, int across, int y) {
        return (across == aperture.left() - 1 || across == aperture.left() + aperture.width())
                && y >= aperture.bottom()
                && y < aperture.bottom() + aperture.height();
    }

    /** NORTH's left rim is world WEST; the same convention rotates with the upstream-facing model. */
    public static BlockState openingState(Direction facing, Aperture aperture, int across, int y) {
        return BeaverStructures.DAM_OPENING
                .getDefaultState()
                .with(BeaverDamOpeningBlock.FACING, facing)
                .with(BeaverDamOpeningBlock.WATERLOGGED, true)
                .with(BeaverDamOpeningBlock.RIM, aperture.rim(across, y));
    }

    public static BlockPos position(BlockPos anchor, Direction upstream, int across, int along, int y) {
        BlockPos column = anchor.offset(upstream.rotateYClockwise(), across).offset(upstream, along);
        return new BlockPos(column.getX(), y, column.getZ());
    }

    public static boolean structural(BlockState state) {
        return state.isOf(BeaverStructures.DAM) || state.isOf(BeaverStructures.DAM_OPENING);
    }

    public static boolean retainsWater(BlockState state) {
        return structural(state) || state.isOf(BeaverStructures.REINFORCED_MUD);
    }
}
