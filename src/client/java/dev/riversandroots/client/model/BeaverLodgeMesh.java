package dev.riversandroots.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.util.Identifier;
import org.joml.Vector3f;

/** Immutable, validated free-rotation faces exported from the supplied Blockbench model. */
final class BeaverLodgeMesh {
    record Point(float x, float y, float z) {
        Vector3f vector() {
            return new Vector3f(x, y, z);
        }
    }

    record UV(float u, float v) {}

    record Face(List<Point> vertices, List<UV> uv, Point normal, String material, boolean shade) {}

    final Map<String, Identifier> textures;
    final String particle;
    final List<Face> faces;

    private BeaverLodgeMesh(Map<String, Identifier> textures, String particle, List<Face> faces) {
        this.textures = Map.copyOf(textures);
        this.particle = particle;
        this.faces = List.copyOf(faces);
    }

    static BeaverLodgeMesh read(Reader reader) {
        try {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            require(root.get("format_version").getAsInt() == 1, "unsupported format_version (expected 1)");
            JsonObject textureObject = root.getAsJsonObject("textures");
            Map<String, Identifier> textures = Map.of(
                    "log",
                    Identifier.of(textureObject.get("log").getAsString()),
                    "mud",
                    Identifier.of(textureObject.get("mud").getAsString()));
            require(
                    textures.get("mud").equals(Identifier.ofVanilla("block/mud")),
                    "material 'mud' must use minecraft:block/mud");
            String particle = root.get("particle").getAsString();
            require(textures.containsKey(particle), "unknown particle material '" + particle + "'");
            JsonArray quads = root.getAsJsonArray("quads");
            require(quads != null && !quads.isEmpty() && quads.size() <= 16384, "quads must contain 1–16384 faces");
            List<Face> faces = new ArrayList<>(quads.size());
            for (int index = 0; index < quads.size(); index++) {
                JsonObject quad = quads.get(index).getAsJsonObject();
                String label = "quad " + index;
                String material = quad.get("material").getAsString();
                require(textures.containsKey(material), label + " uses unknown material '" + material + "'");
                JsonArray vertices = quad.getAsJsonArray("vertices"), uv = quad.getAsJsonArray("uv");
                require(vertices.size() == 4 && uv.size() == 4, label + " must have four vertices and four UV pairs");
                List<Point> points = new ArrayList<>(4);
                List<UV> coordinates = new ArrayList<>(4);
                for (int vertex = 0; vertex < 4; vertex++) {
                    points.add(point(vertices.get(vertex), label + " vertex " + vertex));
                    JsonArray pair = uv.get(vertex).getAsJsonArray();
                    require(pair.size() == 2, label + " UV pair must have two values");
                    float u = number(pair.get(0), label + " u"), v = number(pair.get(1), label + " v");
                    require(
                            u >= 0 && u <= 16 && v >= 0 && v <= 16,
                            label + " UV must be within 0–16 sprite coordinates");
                    coordinates.add(new UV(u, v));
                }
                Point normal = point(quad.get("normal"), label + " normal");
                Vector3f n = normal.vector(),
                        edge1 = points.get(1).vector().sub(points.get(0).vector()),
                        edge2 = points.get(2).vector().sub(points.get(0).vector());
                require(Math.abs(n.lengthSquared() - 1) < .002f, label + " normal is not unit length");
                Vector3f cross = edge1.cross(edge2);
                require(cross.lengthSquared() > 1e-10f, label + " has degenerate geometry");
                require(cross.normalize().dot(n) > .999f, label + " winding disagrees with its outward normal");
                require(
                        Math.abs(points.get(3)
                                        .vector()
                                        .sub(points.get(0).vector())
                                        .dot(n))
                                < .002f,
                        label + " is not planar");
                boolean shade = !quad.has("shade") || quad.get("shade").getAsBoolean();
                faces.add(new Face(List.copyOf(points), List.copyOf(coordinates), normal, material, shade));
            }
            return new BeaverLodgeMesh(textures, particle, faces);
        } catch (RuntimeException problem) {
            if (problem instanceof IllegalArgumentException
                    && problem.getMessage() != null
                    && problem.getMessage().startsWith("Invalid Rivers and Roots lodge mesh:")) throw problem;
            throw new IllegalArgumentException("Invalid Rivers and Roots lodge mesh: " + problem.getMessage(), problem);
        }
    }

    private static Point point(JsonElement value, String label) {
        JsonArray array = value.getAsJsonArray();
        require(array.size() == 3, label + " must have three values");
        return new Point(number(array.get(0), label), number(array.get(1), label), number(array.get(2), label));
    }

    private static float number(JsonElement value, String label) {
        float number = value.getAsFloat();
        require(Float.isFinite(number), label + " must be finite");
        return number;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException("Invalid Rivers and Roots lodge mesh: " + message);
    }
}
