package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.fishery.TransportRoutePicker.Key;
import dev.riversandroots.fishery.TransportRoutePicker.Segment;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class TransportRouteStrokesTest {
    private static final List<Key> ROUTE = List.of(new Key(1, 2));

    private static Segment segment(double ax, double ay, double bx, double by) {
        return new Segment(ax, ay, bx, by, ROUTE);
    }

    private static List<double[]> quads(List<Segment> segments, double halfWidth) {
        List<double[]> quads = new ArrayList<>();
        TransportRouteStrokes.quads(
                TransportRouteStrokes.outline(segments),
                halfWidth,
                (x0, y0, x1, y1, x2, y2, x3, y3) -> quads.add(new double[] {x0, y0, x1, y1, x2, y2, x3, y3}));
        return quads;
    }

    /** Samples an off-grid lattice; a translucent layer must cover each point at most once. */
    private static int[] coverage(List<double[]> quads, double minX, double minY, double maxX, double maxY) {
        int once = 0, overlapped = 0;
        for (double x = minX + .0137; x < maxX; x += .05)
            for (double y = minY + .0291; y < maxY; y += .05) {
                int hits = 0;
                for (double[] q : quads) if (inside(q, x, y)) hits++;
                if (hits == 1) once++;
                if (hits > 1) overlapped++;
            }
        return new int[] {once, overlapped};
    }

    private static boolean inside(double[] q, double x, double y) {
        boolean negative = false, positive = false;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            double cross = (q[j * 2] - q[i * 2]) * (y - q[i * 2 + 1]) - (q[j * 2 + 1] - q[i * 2 + 1]) * (x - q[i * 2]);
            if (cross < 0) negative = true;
            if (cross > 0) positive = true;
        }
        return !(negative && positive);
    }

    private static double area(double[] q) {
        double area = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            area += q[i * 2] * q[j * 2 + 1] - q[j * 2] * q[i * 2 + 1];
        }
        return area / 2;
    }

    @Test
    void aSplitStraightLineDoesNotDoubleItsGlowAtTheJoin() {
        var quads = quads(List.of(segment(0, 0, 10, 0), segment(10, 0, 20, 0)), 2);
        int[] cover = coverage(quads, -1, -3, 21, 3);
        assertEquals(0, cover[1], "Collinear pieces abut exactly");
        assertEquals(80, quads.stream().mapToDouble(q -> Math.abs(area(q))).sum(), 1e-9);
    }

    @Test
    void aRightAngleBendIsMitredWithoutOverlapOrANotch() {
        // Opposite orientations: the overlay does not guarantee segments run head to tail.
        var quads = quads(List.of(segment(0, 0, 10, 0), segment(10, 10, 10, 0)), 2);
        int[] cover = coverage(quads, -1, -3, 13, 11);
        assertEquals(0, cover[1], "The two arms share the mitre edge instead of overlapping");
        // A mitred L of centre-line length 20 and width 4 has exactly this area.
        assertEquals(80, quads.stream().mapToDouble(q -> Math.abs(area(q))).sum(), 1e-9);
        boolean outerCorner = quads.stream().anyMatch(q -> {
            for (int i = 0; i < 4; i++)
                if (Math.abs(q[i * 2] - 12) < 1e-9 && Math.abs(q[i * 2 + 1] + 2) < 1e-9) return true;
            return false;
        });
        assertTrue(outerCorner, "The outside of the bend is filled to its sharp corner");
    }

    @Test
    void aBranchStartsAtTheEdgeOfTheLineItLeaves() {
        var quads = quads(List.of(segment(0, 0, 10, 0), segment(10, 0, 20, 0), segment(10, 0, 10, 8)), 1.5);
        int[] cover = coverage(quads, -1, -2, 21, 9);
        assertEquals(0, cover[1], "A junction is drawn once");
        double[] branch = quads.get(2);
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) nearest = Math.min(nearest, branch[i * 2 + 1]);
        assertEquals(1.5, nearest, 1e-9);
    }

    @Test
    void everyQuadIsWoundLikeAGuiFillAndNeverCrosses() {
        var segments = List.of(
                segment(0, 0, 10, 0),
                segment(10, 0, 10, 1),
                segment(10, 1, 20, 1),
                segment(20, 1, 24, 9),
                segment(24, 9, 3, 30));
        for (double width : new double[] {.4, 1, 3, 6}) {
            for (double[] q : quads(segments, width)) {
                assertTrue(area(q) <= 0, "Wound with a negative screen-space area");
                // Edges of a quad that crossed itself would not keep one turning direction.
                double previous = 0;
                for (int i = 0; i < 4; i++) {
                    int j = (i + 1) % 4, k = (i + 2) % 4;
                    double cross = (q[j * 2] - q[i * 2]) * (q[k * 2 + 1] - q[j * 2 + 1])
                            - (q[j * 2 + 1] - q[i * 2 + 1]) * (q[k * 2] - q[j * 2]);
                    if (Math.abs(cross) < 1e-9) continue;
                    assertTrue(previous == 0 || Math.signum(cross) == Math.signum(previous), "Convex at " + width);
                    previous = cross;
                }
            }
        }
    }

    @Test
    void degenerateAndInvalidInputDrawsNothing() {
        assertTrue(quads(List.of(segment(4, 4, 4, 4)), 2).isEmpty());
        assertTrue(quads(List.of(segment(0, 0, 5, 0)), 0).isEmpty());
        assertTrue(quads(List.of(segment(0, 0, 5, 0)), Double.NaN).isEmpty());
        assertTrue(quads(List.of(), 2).isEmpty());
    }
}
