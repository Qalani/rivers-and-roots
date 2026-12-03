package dev.riversandroots.client.survey;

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

/** Unique river segments share geometry while retaining every selectable endpoint pair. */
public final class TransportWorldOverlay {
    public record Marker(BlockPos pos, int number, double x, double y) {}

    private record BoatMarker(double x, double y, boolean assigned) {}

    private record Edge(BlockPos lower, boolean alongX) {}

    private record Row(int y, int fixed, boolean alongX) {}

    private record Member(int coordinate, List<Key> routes) {}

    private record Span(BlockPos from, BlockPos to, List<Key> routes) {}

    /** One step of a wagon road that climbs or drops a block; drawn on its own, never merged into a row. */
    private record Slope(BlockPos from, BlockPos to) {}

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
    // Overland wagon roads use the same glow in a deeper amber, so roads and rivers read apart at a glance.
    private static final List<Layer> ROAD =
            glow(SurveyHighlightPalette.ROAD, new double[] {4.5, 3.5, 2.5, 1.75}, new int[] {12, 16, 22, 34}, 1, 235);
    private static final List<Layer> ROAD_HOVERED =
            glow(SurveyHighlightPalette.ROAD, new double[] {5.5, 4.25, 3, 2}, new int[] {16, 24, 34, 50}, 1.1, 255);
    // Porter Hut footpaths: a short, pale moss line, only ever drawn once linked.
    private static final List<Layer> FOOTPATH =
            glow(SurveyHighlightPalette.FOOTPATH, new double[] {3.5, 2.5, 1.75}, new int[] {14, 22, 34}, 1, 235);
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
    private static List<Span> spans = List.of();
    private static Map<Key, TransportHubPayload.RouteView> routes = Map.of();
    private static List<Saved> saved = List.of();
    /** Routes between Wagon Depots. */
    private static Set<Key> roads = Set.of();
    /** Linked Porter Hut footpaths; huts have no candidate routes, only their own planned path. */
    private static Set<Key> footpaths = Set.of();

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

    /** Whether this route joins two Wagon Depots rather than two river landings. */
    public static boolean road(Key key) {
        return roads.contains(key);
    }

    /** Whether this line is a linked Porter Hut footpath, keyed from its hut to the hut it carries to. */
    public static boolean footpath(Key key) {
        return footpaths.contains(key);
    }

    private static boolean footpath(List<Key> keys) {
        for (Key key : keys) if (footpaths.contains(key)) return true;
        return false;
    }

    private static boolean road(List<Key> keys) {
        for (Key key : keys) if (roads.contains(key)) return true;
        return false;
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
        Set<Key> nextFootpaths = new HashSet<>();
        for (var landing : data.landings()) {
            if (landing.hasDestination())
                save(landing, landing.destination(), landing.route(), candidates, linked, nextFootpaths);
            // A stop's other routes draw the same way as the one its panel shows.
            for (var other : landing.otherRoutes())
                save(landing, other.destination(), other.path(), candidates, linked, nextFootpaths);
        }
        if (data.session().equals(session) && data.routesRevision() == revision && linked.equals(saved)) {
            saved = linked;
            return;
        }
        session = data.session();
        revision = data.routesRevision();
        saved = List.copyOf(linked);
        footpaths = Set.copyOf(nextFootpaths);
        Set<Long> depots = new HashSet<>();
        for (var landing : data.landings())
            if (landing.land()) depots.add(landing.pos().asLong());
        Set<Key> nextRoads = new HashSet<>();
        Map<Key, TransportHubPayload.RouteView> nextRoutes = new LinkedHashMap<>();
        Map<Edge, LinkedHashSet<Key>> edges = new LinkedHashMap<>();
        Map<Slope, LinkedHashSet<Key>> slopes = new LinkedHashMap<>();
        for (var route : data.candidates()) {
            Key key = key(route);
            nextRoutes.put(key, route);
            if (depots.contains(route.start().asLong())) nextRoads.add(key);
            addEdges(edges, slopes, key, route.path());
        }
        for (var path : saved) addEdges(edges, slopes, path.key(), path.path());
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
        slopes.forEach((slope, members) -> nextSpans.add(new Span(slope.from(), slope.to(), List.copyOf(members))));
        roads = Set.copyOf(nextRoads);
        routes = Collections.unmodifiableMap(nextRoutes);
        spans = List.copyOf(nextSpans);
    }

    private static void save(
            TransportHubPayload.LandingView landing,
            BlockPos destination,
            List<BlockPos> path,
            Set<Key> candidates,
            List<Saved> linked,
            Set<Key> footpaths) {
        if (path.size() < 2) return;
        Key key = new Key(landing.pos().asLong(), destination.asLong());
        if (landing.walk()) {
            footpaths.add(key);
            linked.add(new Saved(key, path));
            return;
        }
        // A saved side-berth connector selects the same feasible endpoint pair.
        if (!candidates.contains(key))
            key = new Key(destination.asLong(), landing.pos().asLong());
        if (candidates.contains(key)) linked.add(new Saved(key, path));
    }

    private static void addEdges(
            Map<Edge, LinkedHashSet<Key>> edges, Map<Slope, LinkedHashSet<Key>> slopes, Key key, List<BlockPos> path) {
        for (int i = 1; i < path.size(); i++) {
            BlockPos a = path.get(i - 1), b = path.get(i);
            if (a.getY() != b.getY()) {
                // A wagon road climbing or dropping one block; ordered so both directions share one slope.
                if (Math.abs(a.getY() - b.getY()) == 1
                        && Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1)
                    slopes.computeIfAbsent(
                                    a.asLong() < b.asLong() ? new Slope(a, b) : new Slope(b, a),
                                    unused -> new LinkedHashSet<>())
                            .add(key);
                continue;
            }
            if (a.getManhattanDistance(b) != 1) continue;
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
        for (var span : spans)
            for (var visible : loadedSpans(context, span)) {
                // River lines float just above the water; road lines run a little above the ground.
                double lift = road(visible.routes()) || footpath(visible.routes()) ? -.2 : .68;
                Vec3d a = visible.from().toCenterPos().add(0, lift, 0),
                        b = visible.to().toCenterPos().add(0, lift, 0);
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
                roadsAvailable = new ArrayList<>(),
                roadsHover = new ArrayList<>(),
                paths = new ArrayList<>(),
                chosen = new ArrayList<>();
        for (var segment : projected) {
            boolean road = road(segment.routes());
            if (selected != null && segment.routes().contains(selected)) chosen.add(segment);
            else if (footpath(segment.routes())) paths.add(segment);
            else if (hovered != null && segment.routes().contains(hovered)) (road ? roadsHover : hover).add(segment);
            else (road ? roadsAvailable : available).add(segment);
        }
        // Widths are set in framebuffer pixels, like the Survey Table's world-space outlines.
        double pixel = 1 / Math.max(1, MinecraftClient.getInstance().getWindow().getScaleFactor());
        stroke(context, available, AVAILABLE, pixel);
        stroke(context, roadsAvailable, ROAD, pixel);
        stroke(context, hover, HOVERED, pixel);
        stroke(context, roadsHover, ROAD_HOVERED, pixel);
        stroke(context, paths, FOOTPATH, pixel);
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
    /** Only chunk boundaries split long spans; there is no per-water-cell rendering scan. */
    private static List<Span> loadedSpans(WorldRenderContext context, Span span) {
        BlockPos from = span.from(), to = span.to();
        if (from.getY() != to.getY()) return loaded(context, from) && loaded(context, to) ? List.of(span) : List.of();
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
