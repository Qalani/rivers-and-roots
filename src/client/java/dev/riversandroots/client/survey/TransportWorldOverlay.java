package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.TransportRoutePicker;
import dev.riversandroots.fishery.TransportRoutePicker.Key;
import dev.riversandroots.network.TransportHubPayload;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Unique river segments share geometry while retaining every selectable endpoint pair. */
public final class TransportWorldOverlay {
    public record Marker(BlockPos pos, int number, double x, double y) {}

    private record BoatMarker(double x, double y, boolean assigned) {}

    private record Edge(BlockPos lower, boolean alongX) {}

    private record Row(int y, int fixed, boolean alongX) {}

    private record Member(int coordinate, List<Key> routes) {}

    private record Span(BlockPos from, BlockPos to, List<Key> routes) {}

    private static List<Marker> markers = List.of();
    private static List<BoatMarker> boats = List.of();
    private static List<TransportRoutePicker.Segment> projected = List.of();
    private static List<Span> spans = List.of();
    private static Map<Key, TransportHubPayload.RouteView> routes = Map.of();
    private static UUID session;
    private static long revision = Long.MIN_VALUE;

    private TransportWorldOverlay() {}

    public static List<Marker> markers() {
        return markers;
    }

    public static Key key(TransportHubPayload.RouteView route) {
        return new Key(route.start().asLong(), route.end().asLong());
    }

    public static TransportHubPayload.RouteView route(Key key) {
        return routes.get(key);
    }

    public static List<TransportRoutePicker.Hit> hits(double x, double y) {
        return TransportRoutePicker.hits(projected, x, y, 7);
    }

    public static void clear() {
        markers = List.of();
        boats = List.of();
        projected = List.of();
        spans = List.of();
        routes = Map.of();
        session = null;
        revision = Long.MIN_VALUE;
    }

    /** Boat, status and rename updates reuse geometry; only graph revisions rebuild it. */
    private static void cache(TransportHubPayload data) {
        if (data.session().equals(session) && data.routesRevision() == revision) return;
        session = data.session();
        revision = data.routesRevision();
        Map<Key, TransportHubPayload.RouteView> nextRoutes = new LinkedHashMap<>();
        Map<Edge, LinkedHashSet<Key>> edges = new LinkedHashMap<>();
        for (var route : data.candidates()) {
            Key key = key(route);
            nextRoutes.put(key, route);
            for (int i = 1; i < route.path().size(); i++) {
                BlockPos a = route.path().get(i - 1), b = route.path().get(i);
                if (a.getY() != b.getY() || a.getManhattanDistance(b) != 1) continue;
                boolean alongX = a.getX() != b.getX();
                BlockPos lower = alongX ? (a.getX() < b.getX() ? a : b) : (a.getZ() < b.getZ() ? a : b);
                edges.computeIfAbsent(new Edge(lower, alongX), unused -> new LinkedHashSet<>())
                        .add(key);
            }
        }
        // Coalesce collinear edges only when every route using them is the same.
        Map<Row, List<Member>> rows = new LinkedHashMap<>();
        edges.forEach((edge, members) -> {
            BlockPos p = edge.lower();
            var row = new Row(p.getY(), edge.alongX() ? p.getZ() : p.getX(), edge.alongX());
            rows.computeIfAbsent(row, unused -> new ArrayList<>())
                    .add(new Member(edge.alongX() ? p.getX() : p.getZ(), List.copyOf(members)));
        });
        List<Span> nextSpans = new ArrayList<>();
        rows.forEach((row, members) -> {
            members.sort(Comparator.comparingInt(Member::coordinate));
            for (int i = 0; i < members.size(); ) {
                Member first = members.get(i++);
                int start = first.coordinate(), end = start + 1;
                while (i < members.size()
                        && members.get(i).coordinate() == end
                        && members.get(i).routes().equals(first.routes())) {
                    end++;
                    i++;
                }
                BlockPos a = row.alongX()
                        ? new BlockPos(start, row.y(), row.fixed())
                        : new BlockPos(row.fixed(), row.y(), start);
                BlockPos b = row.alongX()
                        ? new BlockPos(end, row.y(), row.fixed())
                        : new BlockPos(row.fixed(), row.y(), end);
                nextSpans.add(new Span(a, b, first.routes()));
            }
        });
        routes = Collections.unmodifiableMap(nextRoutes);
        spans = List.copyOf(nextSpans);
    }
    /** Capture geometry from the actual world pass, before a shader can replace its matrices. */
    public static void render(WorldRenderContext context) {
        var data = TransportCameraController.data();
        if (data == null) {
            clear();
            return;
        }
        cache(data);
        var client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof TransportHubScreen screen)) {
            projected = List.of();
            return;
        }
        Vec3d eye = context.camera().getPos();
        Matrix4f view = context.positionMatrix(), projection = context.projectionMatrix();
        List<Marker> points = new ArrayList<>();
        List<BoatMarker> moving = new ArrayList<>();
        List<TransportRoutePicker.Segment> segments = new ArrayList<>();
        var v = screen.viewport();
        var viewport = new TransportRoutePicker.Viewport(
                v.frameWidth(), v.frameHeight(), v.left(), v.top(), v.right(), v.bottom());
        for (var span : spans)
            for (var visible : loadedSpans(context, span)) {
                Vec3d a = visible.from().toCenterPos().add(0, .68, 0),
                        b = visible.to().toCenterPos().add(0, .68, 0);
                var segment = TransportRoutePicker.project(
                        clip(a, eye, view, projection), clip(b, eye, view, projection), viewport, visible.routes());
                if (segment != null) segments.add(segment);
            }
        int number = 0;
        for (var landing : data.landings()) {
            number++;
            BlockPos p = landing.pos();
            if (!loaded(context, p)) continue;
            var point = screenPoint(
                    new Vec3d(p.getX() + .5, p.getY() + 1.6, p.getZ() + .5), eye, view, projection, viewport);
            if (point != null) points.add(new Marker(p, number, point[0], point[1]));
            // A saved side-berth connector selects the same feasible endpoint pair.
            Key journeyKey = new Key(p.asLong(), landing.destination().asLong());
            if (!routes.containsKey(journeyKey))
                journeyKey = new Key(landing.destination().asLong(), p.asLong());
            boolean selectable = landing.hasDestination() && routes.containsKey(journeyKey);
            var route = landing.route();
            for (int i = 1; i < route.size(); i++) {
                BlockPos a = route.get(i - 1), b = route.get(i);
                if (selectable && loaded(context, a) && loaded(context, b)) {
                    var segment = TransportRoutePicker.project(
                            clip(a.toCenterPos().add(0, .69, 0), eye, view, projection),
                            clip(b.toCenterPos().add(0, .69, 0), eye, view, projection),
                            viewport,
                            List.of(journeyKey));
                    if (segment != null) segments.add(segment);
                }
            }
        }
        for (var boat : data.boats()) {
            if (!loaded(context, BlockPos.ofFloored(boat.pos()))) continue;
            var point = screenPoint(boat.pos().add(0, .75, 0), eye, view, projection, viewport);
            if (point != null) moving.add(new BoatMarker(point[0], point[1], boat.assigned()));
        }
        markers = List.copyOf(points);
        boats = List.copyOf(moving);
        projected = List.copyOf(segments);
    }

    private static double[] screenPoint(
            Vec3d point, Vec3d eye, Matrix4f view, Matrix4f projection, TransportRoutePicker.Viewport viewport) {
        var c = clip(point, eye, view, projection);
        if (c.w() <= 0 || Math.abs(c.x() / c.w()) > 1 || Math.abs(c.y() / c.w()) > 1 || Math.abs(c.z() / c.w()) > 1)
            return null;
        double x = (c.x() / c.w() + 1) * .5 * viewport.width(), y = (1 - c.y() / c.w()) * .5 * viewport.height();
        return x < viewport.left() || x > viewport.right() || y < viewport.top() || y > viewport.bottom()
                ? null
                : new double[] {x, y};
    }

    public static boolean hasVisibleRoutes() {
        return !projected.isEmpty();
    }
    /** Draw after world post-processing, using the exact segments also used for mouse picking. */
    public static void drawRoutes(DrawContext context, Key highlighted) {
        // Match the survey's fine luminous annotations without relying on a shader's bloom.
        // Geometry and the generous mouse target are unchanged: only the visible stroke narrows.
        for (var segment : projected)
            stroke(context, segment, 2.25, SurveyHighlightPalette.alpha(SurveyHighlightPalette.RIVER, 24));
        for (var segment : projected)
            stroke(context, segment, 1.05, SurveyHighlightPalette.alpha(SurveyHighlightPalette.RIVER, 64));
        for (var segment : projected)
            stroke(context, segment, .45, SurveyHighlightPalette.alpha(SurveyHighlightPalette.RIVER, 245));
        if (highlighted != null) {
            for (var segment : projected)
                if (segment.routes().contains(highlighted))
                    stroke(context, segment, 2.8, SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 30));
            for (var segment : projected)
                if (segment.routes().contains(highlighted))
                    stroke(context, segment, 1.3, SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 86));
            for (var segment : projected)
                if (segment.routes().contains(highlighted))
                    stroke(context, segment, .6, SurveyHighlightPalette.alpha(SurveyHighlightPalette.FOCUS, 255));
        }
        for (var boat : boats) {
            int x = (int) Math.round(boat.x()), y = (int) Math.round(boat.y());
            context.fill(x - 3, y - 3, x + 4, y + 4, 0xE8102629);
            int color = boat.assigned() ? 0xFFEEF2D5 : 0xFFE4B8FA;
            context.fill(x - 2, y - 1, x + 3, y + 2, color);
            context.fill(x - 1, y - 2, x + 2, y + 3, color);
        }
    }

    private static void stroke(DrawContext context, TransportRoutePicker.Segment line, double halfWidth, int color) {
        double dx = line.bx() - line.ax(), dy = line.by() - line.ay(), length = Math.hypot(dx, dy);
        if (!Double.isFinite(length)) return;
        var matrix = context.getMatrices();
        matrix.push();
        matrix.translate(line.ax(), line.ay(), 0);
        matrix.multiply(RotationAxis.POSITIVE_Z.rotation((float) Math.atan2(dy, dx)));
        // Subpixel GUI quads retain their fine width regardless of zoom, fog or shader bloom.
        matrix.scale(1, (float) halfWidth, 1);
        context.fill(-1, -1, (int) Math.ceil(length) + 1, 1, color);
        matrix.pop();
    }

    private static boolean loaded(WorldRenderContext context, BlockPos p) {
        return context.world().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }
    /** Only chunk boundaries split long spans; there is no per-water-cell rendering scan. */
    private static List<Span> loadedSpans(WorldRenderContext context, Span span) {
        BlockPos from = span.from(), to = span.to();
        boolean alongX = from.getX() != to.getX();
        int at = alongX ? from.getX() : from.getZ(), end = alongX ? to.getX() : to.getZ(), start = Integer.MIN_VALUE;
        int fixed = alongX ? from.getZ() : from.getX();
        List<Span> visible = new ArrayList<>();
        while (at < end) {
            int boundary = ((at >> 4) + 1) * 16;
            int next = Math.min(end, at == boundary - 1 ? at + 1 : boundary - 1);
            boolean shown = alongX
                    ? context.world().isChunkLoaded(at >> 4, fixed >> 4)
                            && context.world().isChunkLoaded(next >> 4, fixed >> 4)
                    : context.world().isChunkLoaded(fixed >> 4, at >> 4)
                            && context.world().isChunkLoaded(fixed >> 4, next >> 4);
            if (shown && start == Integer.MIN_VALUE) start = at;
            if (!shown && start != Integer.MIN_VALUE) {
                visible.add(span(from, alongX, start, at, span.routes()));
                start = Integer.MIN_VALUE;
            }
            at = next;
        }
        if (start != Integer.MIN_VALUE) visible.add(span(from, alongX, start, end, span.routes()));
        return visible;
    }

    private static Span span(BlockPos from, boolean alongX, int start, int end, List<Key> routes) {
        return new Span(
                alongX ? new BlockPos(start, from.getY(), from.getZ()) : new BlockPos(from.getX(), from.getY(), start),
                alongX ? new BlockPos(end, from.getY(), from.getZ()) : new BlockPos(from.getX(), from.getY(), end),
                routes);
    }

    private static TransportRoutePicker.ClipPoint clip(Vec3d p, Vec3d eye, Matrix4f view, Matrix4f projection) {
        Vector4f c = new Vector4f((float) (p.x - eye.x), (float) (p.y - eye.y), (float) (p.z - eye.z), 1)
                .mul(view)
                .mul(projection);
        return new TransportRoutePicker.ClipPoint(c.x, c.y, c.z, c.w);
    }
}
