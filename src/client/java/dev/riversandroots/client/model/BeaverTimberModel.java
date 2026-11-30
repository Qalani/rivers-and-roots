package dev.riversandroots.client.model;

import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

/**
 * The supplied long-log.json cuboid, translated to a grip at its near end.
 * Dimensions and all six face UV rectangles are kept exactly as supplied.
 * Entity-space Y points down; the source's upper and lower faces are converted here.
 */
public final class BeaverTimberModel {
    public static final Identifier TEXTURE = Identifier.of("riversandroots", "textures/block/beaver_long_log.png");
    public static final float LENGTH = 2f, THICKNESS = .25f, BRANCH_SCALE = .4f;
    private static final float H = THICKNESS / 2;
    private static final float[][][] VERTICES = {
        {{H, -H, 0}, {-H, -H, 0}, {-H, H, 0}, {H, H, 0}},
        {{H, -H, LENGTH}, {H, -H, 0}, {H, H, 0}, {H, H, LENGTH}},
        {{-H, -H, LENGTH}, {H, -H, LENGTH}, {H, H, LENGTH}, {-H, H, LENGTH}},
        {{-H, -H, 0}, {-H, -H, LENGTH}, {-H, H, LENGTH}, {-H, H, 0}},
        {{-H, -H, 0}, {H, -H, 0}, {H, -H, LENGTH}, {-H, -H, LENGTH}},
        {{-H, H, LENGTH}, {H, H, LENGTH}, {H, H, 0}, {-H, H, 0}}
    };
    private static final float[][] NORMALS = {{0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {0, -1, 0}, {0, 1, 0}};
    // north, east, south, west, up, down. Source UV units are normalized to 0..16.
    private static final float[][] UV = {
        {2, 2, 3, 3}, {0, 0, 8, 1}, {2, 2, 3, 3}, {0, 1, 8, 2}, {0, 2, 1, 10}, {1, 2, 2, 10}
    };

    private BeaverTimberModel() {}

    public static void render(MatrixStack matrices, VertexConsumer vertices, int light, int overlay) {
        MatrixStack.Entry entry = matrices.peek();
        for (int face = 0; face < 6; face++)
            for (int corner = 0; corner < 4; corner++) {
                float[] position = VERTICES[face][corner], normal = NORMALS[face], uv = UV[face];
                float u = (corner == 0 || corner == 3 ? uv[2] : uv[0]) / 16;
                float v = (corner < 2 ? uv[1] : uv[3]) / 16;
                vertices.vertex(entry.getPositionMatrix(), position[0], position[1], position[2])
                        .color(255, 255, 255, 255)
                        .texture(u, v)
                        .overlay(overlay)
                        .light(light)
                        .normal(entry, normal[0], normal[1], normal[2]);
            }
    }
}
