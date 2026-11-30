package dev.riversandroots.fishery;

import java.util.*;

/** Screen-space picking for the exact clipped route segments that the world overlay renders. */
public final class TransportRoutePicker {
    public record Key(long first, long second) {}

    public record ClipPoint(double x, double y, double z, double w) {}

    public record Viewport(double width, double height, double left, double top, double right, double bottom) {}

    public record Segment(double ax, double ay, double bx, double by, List<Key> routes) {
        public Segment {
            routes = List.copyOf(routes);
        }
    }

    public record Hit(Key key, double distance) {}

    private TransportRoutePicker() {}

    /** Homogeneous clipping prevents behind-camera geometry becoming a clickable line across the map. */
    public static Segment project(ClipPoint a, ClipPoint b, Viewport viewport, List<Key> routes) {
        if (!finite(a) || !finite(b) || viewport.width <= 0 || viewport.height <= 0) return null;
        double[] interval = {0, 1};
        if (!clip(a.x + a.w, b.x + b.w, interval)
                || !clip(a.w - a.x, b.w - b.x, interval)
                || !clip(a.y + a.w, b.y + b.w, interval)
                || !clip(a.w - a.y, b.w - b.y, interval)
                || !clip(a.z + a.w, b.z + b.w, interval)
                || !clip(a.w - a.z, b.w - b.z, interval)
                || !clip(a.w - 1e-8, b.w - 1e-8, interval)) return null;
        ClipPoint from = lerp(a, b, interval[0]), to = lerp(a, b, interval[1]);
        double ax = (from.x / from.w + 1) * .5 * viewport.width, ay = (1 - from.y / from.w) * .5 * viewport.height;
        double bx = (to.x / to.w + 1) * .5 * viewport.width, by = (1 - to.y / to.w) * .5 * viewport.height;
        interval[0] = 0;
        interval[1] = 1;
        if (!clip(ax - viewport.left, bx - viewport.left, interval)
                || !clip(viewport.right - ax, viewport.right - bx, interval)
                || !clip(ay - viewport.top, by - viewport.top, interval)
                || !clip(viewport.bottom - ay, viewport.bottom - by, interval)) return null;
        return new Segment(
                ax + (bx - ax) * interval[0],
                ay + (by - ay) * interval[0],
                ax + (bx - ax) * interval[1],
                ay + (by - ay) * interval[1],
                routes);
    }

    private static boolean finite(ClipPoint p) {
        return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z) && Double.isFinite(p.w);
    }

    private static ClipPoint lerp(ClipPoint a, ClipPoint b, double t) {
        return new ClipPoint(
                a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t, a.w + (b.w - a.w) * t);
    }

    private static boolean clip(double start, double end, double[] interval) {
        if (start < 0 && end < 0) return false;
        if (start < 0) interval[0] = Math.max(interval[0], start / (start - end));
        else if (end < 0) interval[1] = Math.min(interval[1], start / (start - end));
        return interval[0] <= interval[1];
    }

    public static List<Hit> hits(List<Segment> segments, double x, double y, double radius) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(radius) || radius < 0) return List.of();
        Map<Key, Double> distances = new LinkedHashMap<>();
        double maximum = radius * radius;
        for (var segment : segments) {
            double distance = squaredDistance(segment, x, y);
            if (!Double.isFinite(distance) || distance > maximum) continue;
            for (var key : segment.routes) distances.merge(key, distance, Math::min);
        }
        return distances.entrySet().stream()
                .map(e -> new Hit(e.getKey(), Math.sqrt(e.getValue())))
                .sorted(Comparator.comparingDouble(Hit::distance))
                .toList();
    }

    private static double squaredDistance(Segment segment, double x, double y) {
        double dx = segment.bx - segment.ax, dy = segment.by - segment.ay, length = dx * dx + dy * dy;
        double t = length <= 1e-12 ? 0 : Math.clamp(((x - segment.ax) * dx + (y - segment.ay) * dy) / length, 0, 1);
        double sx = segment.ax + dx * t - x, sy = segment.ay + dy * t - y;
        return sx * sx + sy * sy;
    }
}
