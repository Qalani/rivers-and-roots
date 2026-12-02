package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Screen-space quads for translucent route strokes. Joined segments share a mitred edge, so a glow layer
 * never overlaps itself at a bend or where a line was split: overlapping translucent quads read as beads.
 */
public final class TransportRouteStrokes {
    /** Receives one quad, already wound like a GUI fill. */
    @FunctionalInterface
    public interface QuadSink {
        void quad(double x0, double y0, double x1, double y1, double x2, double y2, double x3, double y3);
    }

    /**
     * End treatment for every segment, independent of stroke width. Each end has a shift along the segment
     * and a half-width vector pointing to its left corner; both scale with the layer's half width.
     */
    public static final class Outline {
        private final List<TransportRoutePicker.Segment> segments;
        private final double[] shift, side;

        private Outline(List<TransportRoutePicker.Segment> segments, double[] shift, double[] side) {
            this.segments = segments;
            this.shift = shift;
            this.side = side;
        }

        public int size() {
            return segments.size();
        }
    }

    /** Below this half-angle sine (about 30 degrees between the two lines) a mitre would spike: use butt ends. */
    private static final double MITRE_LIMIT = .26;

    private TransportRouteStrokes() {}

    public static Outline outline(List<TransportRoutePicker.Segment> segments) {
        int n = segments.size();
        double[] shift = new double[n * 4], side = new double[n * 4];
        Map<Long, List<Integer>> vertices = new HashMap<>();
        for (int i = 0; i < n; i++) {
            var s = segments.get(i);
            double dx = s.bx() - s.ax(), dy = s.by() - s.ay(), length = Math.hypot(dx, dy);
            if (!(length > 1e-6)) continue;
            // Butt ends until a neighbour is found: the left side of a -> b.
            for (int end = 0; end < 2; end++) {
                side[i * 4 + end * 2] = -dy / length;
                side[i * 4 + end * 2 + 1] = dx / length;
            }
            vertices.computeIfAbsent(key(s.ax(), s.ay()), unused -> new ArrayList<>(2))
                    .add(i * 2);
            vertices.computeIfAbsent(key(s.bx(), s.by()), unused -> new ArrayList<>(2))
                    .add(i * 2 + 1);
        }
        for (var ends : vertices.values()) {
            if (ends.size() < 2) continue;
            // The most nearly opposite pair continues through the vertex; any other line is a branch.
            int first = -1, second = -1;
            double best = Double.MAX_VALUE;
            for (int a = 0; a < ends.size(); a++)
                for (int b = a + 1; b < ends.size(); b++) {
                    double dot = dot(away(segments, ends.get(a)), away(segments, ends.get(b)));
                    if (dot < best) {
                        best = dot;
                        first = ends.get(a);
                        second = ends.get(b);
                    }
                }
            mitre(segments, first, second, side);
            if (ends.size() == 2) continue;
            double[] through = away(segments, first);
            for (int end : ends) {
                if (end == first || end == second) continue;
                // A branch starts at the edge of the line it leaves instead of overlapping it.
                double[] t = away(segments, end);
                double sine = Math.abs(t[0] * through[1] - t[1] * through[0]);
                double distance = 1 / Math.max(.5, sine);
                shift[end * 2] = t[0] * distance;
                shift[end * 2 + 1] = t[1] * distance;
            }
        }
        return new Outline(List.copyOf(segments), shift, side);
    }

    /** Emits one quad per segment for a stroke of the given half width. */
    public static void quads(Outline outline, double halfWidth, QuadSink sink) {
        if (!(halfWidth > 0) || !Double.isFinite(halfWidth)) return;
        double w = halfWidth;
        for (int i = 0; i < outline.segments.size(); i++) {
            var s = outline.segments.get(i);
            double dx = s.bx() - s.ax(), dy = s.by() - s.ay(), length = Math.hypot(dx, dy);
            if (!(length > 1e-6) || !Double.isFinite(length)) continue;
            int o = i * 4;
            double ax = s.ax() + outline.shift[o] * w, ay = s.ay() + outline.shift[o + 1] * w;
            double bx = s.bx() + outline.shift[o + 2] * w, by = s.by() + outline.shift[o + 3] * w;
            double[] q = {
                ax + outline.side[o] * w,
                ay + outline.side[o + 1] * w,
                bx + outline.side[o + 2] * w,
                by + outline.side[o + 3] * w,
                bx - outline.side[o + 2] * w,
                by - outline.side[o + 3] * w,
                ax - outline.side[o] * w,
                ay - outline.side[o + 1] * w
            };
            // A short jog between two bends can be narrower than a wide glow: crossed edges would draw a
            // bow tie, so that layer falls back to plain ends for this one segment.
            double ux = dx / length, uy = dy / length;
            if ((q[2] - q[0]) * ux + (q[3] - q[1]) * uy < 0 || (q[4] - q[6]) * ux + (q[5] - q[7]) * uy < 0) {
                double nx = -uy * w, ny = ux * w;
                q = new double[] {
                    s.ax() + nx,
                    s.ay() + ny,
                    s.bx() + nx,
                    s.by() + ny,
                    s.bx() - nx,
                    s.by() - ny,
                    s.ax() - nx,
                    s.ay() - ny
                };
            }
            emit(q, sink);
        }
    }

    /** GUI fills are wound with a negative screen-space area; match it so face culling never hides a stroke. */
    private static void emit(double[] q, QuadSink sink) {
        double area = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            area += q[i * 2] * q[j * 2 + 1] - q[j * 2] * q[i * 2 + 1];
        }
        if (area <= 0) sink.quad(q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7]);
        else sink.quad(q[6], q[7], q[4], q[5], q[2], q[3], q[0], q[1]);
    }

    private static void mitre(List<TransportRoutePicker.Segment> segments, int first, int second, double[] side) {
        double[] t1 = away(segments, first), t2 = away(segments, second);
        double cosine = dot(t1, t2);
        if (cosine < -.9999) return; // Straight on: butt ends already share their edge.
        double sineHalf = Math.sqrt((1 - cosine) / 2);
        if (sineHalf < MITRE_LIMIT) return;
        double mx = t1[0] + t2[0], my = t1[1] + t2[1], m = Math.hypot(mx, my);
        mx /= m * sineHalf;
        my /= m * sineHalf;
        for (int end : new int[] {first, second}) {
            int o = end * 2;
            // Keep the mitre vector on the same (left) side as the segment's own normal.
            double sign = side[o] * mx + side[o + 1] * my < 0 ? -1 : 1;
            side[o] = mx * sign;
            side[o + 1] = my * sign;
        }
    }

    /** Unit direction from an end's vertex along its own segment. */
    private static double[] away(List<TransportRoutePicker.Segment> segments, int end) {
        var s = segments.get(end / 2);
        double dx = s.bx() - s.ax(), dy = s.by() - s.ay(), length = Math.hypot(dx, dy);
        return end % 2 == 0 ? new double[] {dx / length, dy / length} : new double[] {-dx / length, -dy / length};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1];
    }

    /** Projected endpoints of one world vertex agree to well within this 1/64 pixel grid. */
    private static long key(double x, double y) {
        return (Math.round(x * 64) << 32) ^ (Math.round(y * 64) & 0xFFFFFFFFL);
    }
}
