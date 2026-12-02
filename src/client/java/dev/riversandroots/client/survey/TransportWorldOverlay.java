package dev.riversandroots.client.survey;

import dev.riversandroots.fishery.TransportCurve;
import dev.riversandroots.fishery.TransportRoutePicker;
import dev.riversandroots.fishery.TransportRoutePicker.Key;
import dev.riversandroots.fishery.TransportRouteStrokes;
import dev.riversandroots.network.TransportHubPayload;
import java.util.*;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Unique river segments share geometry while retaining every selectable endpoint pair. Each run of edges used by the
 * same routes is drawn once, as the smooth curve a skiff sweeps along rather than square steps along the grid.
 */
public final class TransportWorldOverlay {
    public record Marker(BlockPos pos, int number, double x, double y) {}

    private record BoatMarker(double x, double y, boolean assigned) {}

    private record Edge(BlockPos lower, boolean alongX) {
        BlockPos upper() {
            return alongX ? lower.east() : lower.south();
        }

        BlockPos other(BlockPos end) {
            return end.equals(lower) ? upper() : lower;
        }
    }

    /** A smoothed run of shared river edges, at the height lines are drawn. */
    private record Line(List<Vec3d> points, List<Key> routes) {}

    /** Lines are split at least this often, so a partly loaded stretch still shows its loaded part. */
    private static final double MAX_PIECE = 4;

    private static final double LINE_HEIGHT = 1.18 - TransportCurve.SURFACE_HEIGHT;

    /** A linked journey's own path, which can leave from a side berth rather than the landing entrance. */
    private record Saved(Key key, List<BlockPos> path) {}

    /** One translucent pass of a stroke. Half widths are physical pixels, so lines stay fine at any GUI scale. */
    private record Layer(double halfWidth, int color) {}

    // Survey Table colours: its blue pool outlines for available routes, its gold highlights for the selection.
    // Each glow is a few faint bands stacked towards the core, so it falls off smoothly rather than reading as
    // an outline; the bands are about one framebuffer pixel apart.
    private static final List<Layer> AVAILABLE =
            glow(SurveyHighlightPalette.BLUE, new double[] {4.5, 3.5, 2.5, 1.75}, new int[] {12, 16, 22, 34}, 1, 235);
    private static final List<Layer> HOVERED =
            glow(SurveyHighlightPalette.BLUE, new double[] {5.5, 4.25, 3, 2}, new int[] {16, 24, 34, 50}, 1.1, 255);
    private static final List<Layer> SELECTED = withCore(
            glow(
                    SurveyHighlightPalette.GOLD,
                    new double[] {7.5, 6, 4.5, 3.25, 2.25},
                    new int[] {12, 18, 26, 38, 60},
                    0,
                    0),
            1.6,
            SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 255));

    private static List<Layer> glow(int rgb, double[] widths, int[] alphas, double core, int coreAlpha) {
        List<Layer> layers = new ArrayList<>();
        for (int i = 0; i < widths.length; i++)
            layers.add(new Layer(widths[i], SurveyHighlightPalette.alpha(rgb, alphas[i])));
        if (core > 0) layers.add(new Layer(core, SurveyHighlightPalette.alpha(rgb, coreAlpha)));
        return List.copyOf(layers);
    }

    private static List<Layer> withCore(List<Layer> glow, double core, int color) {
        List<Layer> layers = new ArrayList<>(glow);
        layers.add(new Layer(core, color));
        return List.copyOf(layers);
    }

    private static List<Marker> markers = List.of();
    private static List<BoatMarker> boats = List.of();
    private static List<TransportRoutePicker.Segment> projected = List.of();
    private static List<Line> lines = List.of();
    private static Map<Key, TransportHubPayload.RouteView> routes = Map.of();
    private static List<Saved> saved = List.of();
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
        lines = List.of();
        routes = Map.of();
        saved = List.of();
        session = null;
        revision = Long.MIN_VALUE;
    }

    /**
     * Boat, status and rename updates reuse geometry; only graph revisions or a changed linked path rebuild it.
     * Linked paths join the same edge graph as candidates, so a shared stretch is drawn once, not twice.
     */
    private static void cache(TransportHubPayload data) {
        Set<Key> candidates = new HashSet<>();
        for (var route : data.candidates()) candidates.add(key(route));
        List<Saved> linked = new ArrayList<>();
        for (var landing : data.landings()) {
            if (!landing.hasDestination() || landing.route().size() < 2) continue;
            // A saved side-berth connector selects the same feasible endpoint pair.
            Key key = new Key(landing.pos().asLong(), landing.destination().asLong());
            if (!candidates.contains(key))
                key = new Key(landing.destination().asLong(), landing.pos().asLong());
            if (candidates.contains(key)) linked.add(new Saved(key, landing.route()));
        }
        if (data.session().equals(session) && data.routesRevision() == revision && linked.equals(saved)) {
            saved = linked;
            return;
        }
        session = data.session();
        revision = data.routesRevision();
        saved = List.copyOf(linked);
        Map<Key, TransportHubPayload.RouteView> nextRoutes = new LinkedHashMap<>();
        Map<Edge, LinkedHashSet<Key>> edges = new LinkedHashMap<>();
        for (var route : data.candidates()) {
            Key key = key(route);
            nextRoutes.put(key, route);
            addEdges(edges, key, route.path());
        }
        for (var path : saved) addEdges(edges, path.key(), path.path());
        routes = Collections.unmodifiableMap(nextRoutes);
        lines = chains(edges);
    }

    /**
     * Splits the edge graph into runs that every route along them shares: a run ends where the river forks or a
     * route joins or leaves. Each run is smoothed on its own, so a shared stretch is still drawn exactly once.
     */
    private static List<Line> chains(Map<Edge, LinkedHashSet<Key>> edges) {
        Map<BlockPos, List<Edge>> touching = new LinkedHashMap<>();
        for (Edge edge : edges.keySet()) {
            touching.computeIfAbsent(edge.lower(), unused -> new ArrayList<>(2)).add(edge);
            touching.computeIfAbsent(edge.upper(), unused -> new ArrayList<>(2)).add(edge);
        }
        Set<Edge> drawn = new HashSet<>();
        List<Line> result = new ArrayList<>();
        // Runs start at forks and route changes; a closed loop with neither starts anywhere on it.
        for (int pass = 0; pass < 2; pass++)
            for (var entry : touching.entrySet()) {
                if (pass == 0 && !joint(entry.getValue(), edges)) continue;
                for (Edge first : entry.getValue()) {
                    if (drawn.contains(first)) continue;
                    List<BlockPos> cells = new ArrayList<>();
                    BlockPos at = entry.getKey();
                    cells.add(at);
                    Edge edge = first;
                    while (true) {
                        drawn.add(edge);
                        at = edge.other(at);
                        cells.add(at);
                        var around = touching.get(at);
                        if (joint(around, edges)) break;
                        Edge next = around.get(0).equals(edge) ? around.get(1) : around.get(0);
                        if (drawn.contains(next)) break;
                        edge = next;
                    }
                    result.add(new Line(points(cells), List.copyOf(edges.get(first))));
                }
            }
        return List.copyOf(result);
    }

    private static boolean joint(List<Edge> around, Map<Edge, LinkedHashSet<Key>> edges) {
        return around.size() != 2 || !edges.get(around.get(0)).equals(edges.get(around.get(1)));
    }

    private static List<Vec3d> points(List<BlockPos> cells) {
        List<Vec3d> points = new ArrayList<>();
        for (Vec3d point : TransportCurve.previewPoints(cells)) {
            Vec3d next = point.add(0, LINE_HEIGHT, 0);
            if (!points.isEmpty()) {
                Vec3d last = points.getLast();
                int pieces = (int) Math.ceil(last.distanceTo(next) / MAX_PIECE);
                for (int n = 1; n < pieces; n++) points.add(last.lerp(next, n / (double) pieces));
            }
            points.add(next);
        }
        return List.copyOf(points);
    }

    private static void addEdges(Map<Edge, LinkedHashSet<Key>> edges, Key key, List<BlockPos> path) {
        for (int i = 1; i < path.size(); i++) {
            BlockPos a = path.get(i - 1), b = path.get(i);
            if (a.getY() != b.getY() || a.getManhattanDistance(b) != 1) continue;
            boolean alongX = a.getX() != b.getX();
            BlockPos lower = alongX ? (a.getX() < b.getX() ? a : b) : (a.getZ() < b.getZ() ? a : b);
            edges.computeIfAbsent(new Edge(lower, alongX), unused -> new LinkedHashSet<>())
                    .add(key);
        }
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
        for (var line : lines) {
            var path = line.points();
            boolean shown = loaded(context, BlockPos.ofFloored(path.getFirst()));
            for (int i = 1; i < path.size(); i++) {
                Vec3d a = path.get(i - 1), b = path.get(i);
                boolean wasShown = shown;
                shown = loaded(context, BlockPos.ofFloored(b));
                if (!wasShown || !shown) continue;
                var segment = TransportRoutePicker.project(
                        clip(a, eye, view, projection), clip(b, eye, view, projection), viewport, line.routes());
                if (segment != null) segments.add(segment);
            }
        }
        int number = 0;
        for (var landing : data.landings()) {
            number++;
            BlockPos p = landing.pos();
            if (!loaded(context, p)) continue;
            var point = screenPoint(
                    new Vec3d(p.getX() + .5, p.getY() + 1.6, p.getZ() + .5), eye, view, projection, viewport);
            if (point != null) points.add(new Marker(p, number, point[0], point[1]));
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
    /**
     * Draw after world post-processing, using the exact segments also used for mouse picking. Available routes
     * are thin pale blue, the hovered one brightens and the selected one turns a slightly wider gold.
     */
    public static void drawRoutes(DrawContext context, @Nullable Key selected, @Nullable Key hovered) {
        List<TransportRoutePicker.Segment> available = new ArrayList<>(),
                hover = new ArrayList<>(),
                chosen = new ArrayList<>();
        for (var segment : projected) {
            if (selected != null && segment.routes().contains(selected)) chosen.add(segment);
            else if (hovered != null && segment.routes().contains(hovered)) hover.add(segment);
            else available.add(segment);
        }
        // Widths are set in framebuffer pixels, like the Survey Table's world-space outlines.
        double pixel = 1 / Math.max(1, MinecraftClient.getInstance().getWindow().getScaleFactor());
        stroke(context, available, AVAILABLE, pixel);
        stroke(context, hover, HOVERED, pixel);
        stroke(context, chosen, SELECTED, pixel);
        for (var boat : boats) {
            int x = (int) Math.round(boat.x()), y = (int) Math.round(boat.y());
            context.fill(x - 3, y - 3, x + 4, y + 4, 0xE8102629);
            int color = boat.assigned() ? SurveyHighlightPalette.alpha(SurveyHighlightPalette.FOCUS, 255) : 0xFFE4B8FA;
            context.fill(x - 2, y - 1, x + 3, y + 2, color);
            context.fill(x - 1, y - 2, x + 2, y + 3, color);
        }
    }

    private static void stroke(
            DrawContext context, List<TransportRoutePicker.Segment> segments, List<Layer> layers, double pixel) {
        if (segments.isEmpty()) return;
        var outline = TransportRouteStrokes.outline(segments);
        Matrix4f matrix = context.getMatrices().peek().getPositionMatrix();
        var buffer = context.getVertexConsumers().getBuffer(RenderLayer.getGui());
        for (var layer : layers)
            TransportRouteStrokes.quads(outline, layer.halfWidth() * pixel, (x0, y0, x1, y1, x2, y2, x3, y3) -> {
                buffer.vertex(matrix, (float) x0, (float) y0, 0).color(layer.color());
                buffer.vertex(matrix, (float) x1, (float) y1, 0).color(layer.color());
                buffer.vertex(matrix, (float) x2, (float) y2, 0).color(layer.color());
                buffer.vertex(matrix, (float) x3, (float) y3, 0).color(layer.color());
            });
        context.draw();
    }

    private static boolean loaded(WorldRenderContext context, BlockPos p) {
        return context.world().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }

    private static TransportRoutePicker.ClipPoint clip(Vec3d p, Vec3d eye, Matrix4f view, Matrix4f projection) {
        Vector4f c = new Vector4f((float) (p.x - eye.x), (float) (p.y - eye.y), (float) (p.z - eye.z), 1)
                .mul(view)
                .mul(projection);
        return new TransportRoutePicker.ClipPoint(c.x, c.y, c.z, c.w);
    }
}
