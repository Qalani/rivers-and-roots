package dev.riversandroots.client.survey;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.network.RestorationPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/** World-space annotations over the real terrain. No terrain proxy or map image is rendered. */
public final class SurveyWorldHighlights {
    private record Edge(double x1, double y1, double z1, double x2, double y2, double z2) {}

    private static List<Edge> boundary = List.of();
    private static List<BlockPos> lastWater = List.of();

    private SurveyWorldHighlights() {}

    public static void clear() {
        boundary = List.of();
        lastWater = List.of();
        SurveyBeaverOverlay.clear();
        SurveyBeaverSites.clear();
        SurveyFishPatches.clear();
    }

    public static void update(RestorationPayload data) {
        if (lastWater.equals(data.water())) return;
        lastWater = data.water();
        Map<Long, BlockPos> columns = new HashMap<>();
        for (BlockPos p : data.water()) columns.put(ChunkPos.toLong(p.getX(), p.getZ()), p);
        List<Edge> edges = new ArrayList<>();
        for (BlockPos p : data.water()) {
            double x = p.getX(), y = p.getY() + 1.07, z = p.getZ();
            if (!columns.containsKey(ChunkPos.toLong(p.getX() - 1, p.getZ())))
                edges.add(new Edge(x, y, z, x, y, z + 1));
            if (!columns.containsKey(ChunkPos.toLong(p.getX() + 1, p.getZ())))
                edges.add(new Edge(x + 1, y, z, x + 1, y, z + 1));
            if (!columns.containsKey(ChunkPos.toLong(p.getX(), p.getZ() - 1)))
                edges.add(new Edge(x, y, z, x + 1, y, z));
            if (!columns.containsKey(ChunkPos.toLong(p.getX(), p.getZ() + 1)))
                edges.add(new Edge(x, y, z + 1, x + 1, y, z + 1));
        }
        boundary = List.copyOf(edges);
    }

    public static void render(WorldRenderContext context) {
        RestorationPayload data = SurveyCameraController.data();
        boolean survey = data != null;
        MinecraftClient client = MinecraftClient.getInstance();
        var task = survey ? SurveyCameraController.selectedTask() : SurveyTaskTracker.task();
        if (survey && (SurveyBeaverSites.visible() || SurveyFishPatches.visible())) task = null;
        if ((!survey && (task == null || client.options.hudHidden)) || context.matrixStack() == null) return;
        Vec3d camera = context.camera().getPos();
        int focused = survey
                ? SurveyCameraController.targetIndex()
                : SurveyTaskTracker.nearestTargetIndex(client.player == null ? camera : client.player.getPos());
        double visibleRadius = client.options.getClampedViewDistance() * 16.0;
        Matrix4f matrix = context.matrixStack().peek().getPositionMatrix();
        ShaderProgram previousShader = RenderSystem.getShader();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.enableDepthTest();
        try {
            if (survey && !boundary.isEmpty()) {
                RenderSystem.lineWidth(2);
                BufferBuilder lines = Tessellator.getInstance()
                        .begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
                for (Edge edge : boundary) {
                    if (Math.abs(edge.x1 - camera.x) > visibleRadius
                            || Math.abs(edge.z1 - camera.z) > visibleRadius
                            || !context.world()
                                    .isChunkLoaded((int) Math.floor(edge.x1) >> 4, (int) Math.floor(edge.z1) >> 4))
                        continue;
                    line(lines, matrix, camera, edge, SurveyHighlightPalette.alpha(SurveyHighlightPalette.RIVER, 218));
                }
                draw(lines);
            }
            if (survey && !SurveyBeaverOverlay.colonies().isEmpty()) {
                RenderSystem.disableDepthTest();
                BufferBuilder lines = Tessellator.getInstance()
                        .begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
                for (var colony : SurveyBeaverOverlay.colonies()) {
                    if (colony.phase().equals("planning")) continue;
                    for (BlockPos p : colony.pondOutline())
                        if (visible(context, p, camera, visibleRadius))
                            square(
                                    lines,
                                    matrix,
                                    camera,
                                    p.getX(),
                                    p.getY() + 1.16,
                                    p.getZ(),
                                    p.getX() + 1,
                                    p.getZ() + 1,
                                    SurveyHighlightPalette.alpha(SurveyHighlightPalette.BLUE, 0xD0));
                    for (BlockPos p : colony.dam())
                        if (visible(context, p, camera, visibleRadius))
                            square(
                                    lines,
                                    matrix,
                                    camera,
                                    p.getX() - .05,
                                    p.getY() + 1.19,
                                    p.getZ() - .05,
                                    p.getX() + 1.05,
                                    p.getZ() + 1.05,
                                    SurveyHighlightPalette.alpha(SurveyHighlightPalette.AMBER, 255));
                    BlockPos p = colony.lodge();
                    if (visible(context, p, camera, visibleRadius)) {
                        square(
                                lines,
                                matrix,
                                camera,
                                p.getX() - .15,
                                p.getY() + 1.4,
                                p.getZ() - .15,
                                p.getX() + 1.15,
                                p.getZ() + 1.15,
                                SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 255));
                        line(
                                lines,
                                matrix,
                                camera,
                                new Edge(
                                        p.getX() + .5,
                                        p.getY() + 1.4,
                                        p.getZ() + .5,
                                        p.getX() + .5,
                                        p.getY() + 3,
                                        p.getZ() + .5),
                                SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 255));
                    }
                }
                draw(lines);
                RenderSystem.enableDepthTest();
            }
            if (survey && SurveyBeaverSites.visible()) renderBeaverSites(context, matrix, camera, visibleRadius);
            if (survey && SurveyFishPatches.visible()) renderFishPatches(context, matrix, camera, visibleRadius);
            if (task != null && !task.targets().isEmpty()) {
                int color = task.complete() ? 0xFF8ED48A : 0xFF000000 | task.color() & 0xFFFFFF;
                BufferBuilder fills =
                        Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
                for (BlockPos p : task.targets())
                    if (context.world().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                        // Markers describe the relevant block column; their pad is
                        // slightly above its surface so water does not hide it.
                        double y = p.getY() + 1.12;
                        top(
                                fills,
                                matrix,
                                camera,
                                p.getX() - .08,
                                y,
                                p.getZ() - .08,
                                p.getX() + 1.08,
                                p.getZ() + 1.08,
                                color & 0xFFFFFF | 0x50000000);
                    }
                draw(fills);
                // The narrow annotation outlines remain legible through reeds
                // and canopy. Only server-supplied task markers are exposed.
                RenderSystem.disableDepthTest();
                BufferBuilder lines = Tessellator.getInstance()
                        .begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
                for (int i = 0; i < task.targets().size(); i++) {
                    BlockPos p = task.targets().get(i);
                    if (!context.world().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) continue;
                    double x = p.getX(), y = p.getY() + 1.14, z = p.getZ();
                    square(lines, matrix, camera, x - .08, y, z - .08, x + 1.08, z + 1.08, color);
                    if (i == focused) {
                        square(
                                lines,
                                matrix,
                                camera,
                                x - .35,
                                y + .05,
                                z - .35,
                                x + 1.35,
                                z + 1.35,
                                SurveyHighlightPalette.alpha(SurveyHighlightPalette.FOCUS, 255));
                        line(
                                lines,
                                matrix,
                                camera,
                                new Edge(x + .5, y, z + .5, x + .5, y + (survey ? 2.5 : 4), z + .5),
                                SurveyHighlightPalette.alpha(SurveyHighlightPalette.FOCUS, 255));
                    }
                }
                draw(lines);
                RenderSystem.enableDepthTest();
            }
        } finally {
            RenderSystem.lineWidth(1);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            if (previousShader != null) RenderSystem.setShader(() -> previousShader);
        }
    }

    private static void renderFishPatches(WorldRenderContext context, Matrix4f matrix, Vec3d camera, double radius) {
        var patches = SurveyFishPatches.patches();
        if (patches.isEmpty()) return;
        BufferBuilder fills =
                Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < patches.size(); i++)
            for (BlockPos p : SurveyFishPatches.cells(i)) {
                if (!visible(context, p, camera, radius)) continue;
                int color = i == SurveyFishPatches.selectedIndex() ? 0x60F4D785 : 0x35D5B66A;
                top(fills, matrix, camera, p.getX(), p.getY() + 1.105, p.getZ(), p.getX() + 1, p.getZ() + 1, color);
            }
        draw(fills);
        RenderSystem.disableDepthTest();
        BufferBuilder lines =
                Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < patches.size(); i++) {
            var patch = patches.get(i);
            BlockPos p = patch.pos();
            if (!visible(context, p, camera, radius)) continue;
            int color =
                    i == SurveyFishPatches.selectedIndex() ? SurveyFishPatches.SELECTED_COLOR : SurveyFishPatches.COLOR;
            double x = p.getX() + .5, y = p.getY() + 1.15, z = p.getZ() + .5;
            // A small fish silhouette marks the centre, with its tail distinct from task targets.
            line(lines, matrix, camera, new Edge(x - .7, y, z, x, y, z - .3), color);
            line(lines, matrix, camera, new Edge(x, y, z - .3, x + .65, y, z), color);
            line(lines, matrix, camera, new Edge(x + .65, y, z, x, y, z + .3), color);
            line(lines, matrix, camera, new Edge(x, y, z + .3, x - .7, y, z), color);
            line(lines, matrix, camera, new Edge(x - .7, y, z, x - 1, y, z - .3), color);
            line(lines, matrix, camera, new Edge(x - 1, y, z - .3, x - 1, y, z + .3), color);
            line(lines, matrix, camera, new Edge(x - 1, y, z + .3, x - .7, y, z), color);
            if (i == SurveyFishPatches.selectedIndex())
                line(lines, matrix, camera, new Edge(x, y, z, x, y + 2, z), color);
        }
        draw(lines);
        RenderSystem.enableDepthTest();
    }

    private static void renderBeaverSites(WorldRenderContext context, Matrix4f matrix, Vec3d camera, double radius) {
        var sites = SurveyBeaverSites.sites();
        if (sites.isEmpty()) return;
        var selected = SurveyBeaverSites.selected();
        RenderSystem.disableDepthTest();
        RenderSystem.lineWidth(2);
        BufferBuilder lines =
                Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
        for (var site : sites) {
            BlockPos p = site.forage();
            if (!visible(context, p, camera, radius)) continue;
            int color = SurveyBeaverSites.color(site.suitability());
            double x = p.getX(), y = p.getY() + .08, z = p.getZ();
            // This is the empty block where the bundle belongs, directly above
            // the checked dry bank; its pad sits on the placement surface.
            square(lines, matrix, camera, x, y, z, x + 1, z + 1, color);
            line(lines, matrix, camera, new Edge(x + .5, y, z + .5, x + .5, y + 1.8, z + .5), color);
            if (site == selected) {
                square(
                        lines,
                        matrix,
                        camera,
                        x - .25,
                        y + .05,
                        z - .25,
                        x + 1.25,
                        z + 1.25,
                        SurveyHighlightPalette.alpha(SurveyHighlightPalette.FOCUS, 255));
                square(lines, matrix, camera, x + .15, y + 1.8, z + .15, x + .85, z + .85, color);
            }
            if (site.suitability() == BeaverSitesPayload.UNSUITABLE) {
                line(lines, matrix, camera, new Edge(x, y + .02, z, x + 1, y + .02, z + 1), color);
                line(lines, matrix, camera, new Edge(x + 1, y + .02, z, x, y + .02, z + 1), color);
            }
        }
        if (selected != null
                && selected.poolCells() > 0
                && (selected.suitability() == BeaverSitesPayload.SUITABLE
                        || selected.suitability() == BeaverSitesPayload.NEEDS_TREES)) {
            for (BlockPos p : selected.workOutline())
                if (visible(context, p, camera, radius)) {
                    square(
                            lines,
                            matrix,
                            camera,
                            p.getX() + .08,
                            p.getY() + 1.17,
                            p.getZ() + .08,
                            p.getX() + .92,
                            p.getZ() + .92,
                            0xFFC89A6D);
                    line(
                            lines,
                            matrix,
                            camera,
                            new Edge(
                                    p.getX() + .18,
                                    p.getY() + 1.18,
                                    p.getZ() + .18,
                                    p.getX() + .82,
                                    p.getY() + 1.18,
                                    p.getZ() + .82),
                            0xFFC89A6D);
                }
            for (BlockPos p : selected.pondOutline())
                if (visible(context, p, camera, radius))
                    square(
                            lines,
                            matrix,
                            camera,
                            p.getX(),
                            p.getY() + 1.2,
                            p.getZ(),
                            p.getX() + 1,
                            p.getZ() + 1,
                            SurveyHighlightPalette.alpha(SurveyHighlightPalette.BLUE, 0xDE));
            for (BlockPos p : selected.dam())
                if (visible(context, p, camera, radius))
                    square(
                            lines,
                            matrix,
                            camera,
                            p.getX() - .05,
                            p.getY() + 1.24,
                            p.getZ() - .05,
                            p.getX() + 1.05,
                            p.getZ() + 1.05,
                            SurveyHighlightPalette.alpha(SurveyHighlightPalette.AMBER, 255));
            BlockPos lodge = selected.lodge();
            if (visible(context, lodge, camera, radius)) {
                double x = lodge.getX(), y = lodge.getY() + .12, z = lodge.getZ();
                square(
                        lines,
                        matrix,
                        camera,
                        x - 1,
                        y,
                        z - 1,
                        x + 2,
                        z + 2,
                        SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 255));
                square(
                        lines,
                        matrix,
                        camera,
                        x,
                        y + 1.5,
                        z,
                        x + 1,
                        z + 1,
                        SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 255));
                line(
                        lines,
                        matrix,
                        camera,
                        new Edge(x + .5, y, z + .5, x + .5, y + 3, z + .5),
                        SurveyHighlightPalette.alpha(SurveyHighlightPalette.WARM_GLOW, 255));
            }
        }
        draw(lines);
        RenderSystem.enableDepthTest();
    }

    private static boolean visible(WorldRenderContext context, BlockPos p, Vec3d camera, double radius) {
        return Math.abs(p.getX() - camera.x) <= radius
                && Math.abs(p.getZ() - camera.z) <= radius
                && context.world().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }

    private static void draw(BufferBuilder builder) {
        BuiltBuffer buffer = builder.endNullable();
        if (buffer != null) BufferRenderer.drawWithGlobalProgram(buffer);
    }

    private static void vertex(BufferBuilder b, Matrix4f matrix, Vec3d c, double x, double y, double z, int color) {
        b.vertex(matrix, (float) (x - c.x), (float) (y - c.y), (float) (z - c.z))
                .color(color);
    }

    private static void line(BufferBuilder b, Matrix4f matrix, Vec3d camera, Edge edge, int color) {
        vertex(b, matrix, camera, edge.x1, edge.y1, edge.z1, color);
        vertex(b, matrix, camera, edge.x2, edge.y2, edge.z2, color);
    }

    private static void square(
            BufferBuilder b,
            Matrix4f matrix,
            Vec3d camera,
            double x1,
            double y,
            double z1,
            double x2,
            double z2,
            int color) {
        line(b, matrix, camera, new Edge(x1, y, z1, x2, y, z1), color);
        line(b, matrix, camera, new Edge(x2, y, z1, x2, y, z2), color);
        line(b, matrix, camera, new Edge(x2, y, z2, x1, y, z2), color);
        line(b, matrix, camera, new Edge(x1, y, z2, x1, y, z1), color);
    }

    private static void top(
            BufferBuilder b,
            Matrix4f matrix,
            Vec3d camera,
            double x1,
            double y,
            double z1,
            double x2,
            double z2,
            int color) {
        vertex(b, matrix, camera, x1, y, z1, color);
        vertex(b, matrix, camera, x2, y, z1, color);
        vertex(b, matrix, camera, x2, y, z2, color);
        vertex(b, matrix, camera, x1, y, z2, color);
    }
}
