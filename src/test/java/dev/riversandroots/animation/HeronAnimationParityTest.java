package dev.riversandroots.animation;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * The runtime pose calculator is a hand-written Java mirror of the animation curves in art/generate_heron.py,
 * which also produces the Blockbench clips and previews. The generator writes sample poses across every phase;
 * the Java runtime must reproduce them, so the game, Blockbench and the previews cannot drift apart.
 */
final class HeronAnimationParityTest {
    @Test
    void javaRuntimeMatchesTheGeneratorsPoses() throws Exception {
        JsonObject data;
        try (var in = HeronAnimationParityTest.class.getResourceAsStream("heron-pose-samples.json")) {
            assertNotNull(in, "Run art/generate_heron.py to write the pose samples");
            data = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
        assertEquals(HeronAnimation.PART_COUNT, data.getAsJsonArray("parts").size(), "Generated bone list matches");
        int checked = 0;
        for (var element : data.getAsJsonArray("samples")) {
            JsonObject sample = element.getAsJsonObject(), in = sample.getAsJsonObject("input");
            HeronAnimation.Pose pose = HeronAnimation.sample(
                    in.get("phase").getAsInt(),
                    in.get("phase_ticks").getAsFloat(),
                    in.get("time_ticks").getAsFloat(),
                    in.get("seed").getAsInt(),
                    in.get("limb_angle").getAsFloat(),
                    in.get("limb_distance").getAsFloat(),
                    in.get("head_yaw").getAsFloat(),
                    in.get("head_pitch").getAsFloat(),
                    in.get("struck").getAsBoolean());
            JsonArray expected = sample.getAsJsonArray("pose");
            for (int part = 0; part < HeronAnimation.PART_COUNT; part++) {
                JsonArray row = expected.get(part).getAsJsonArray();
                String name = data.getAsJsonArray("parts").get(part).getAsString();
                for (int channel = 0; channel < 9; channel++) {
                    float want = row.get(channel).getAsFloat(), got = pose.get(part, channel);
                    int c = channel;
                    // Java evaluates in float, Python in double; large clock values cost a little
                    // precision, which scale channels such as the eyelids magnify.
                    assertEquals(
                            want,
                            got,
                            2e-3F + Math.abs(want) * 1e-3F,
                            () -> name + " channel " + c + " for input " + in);
                }
            }
            checked++;
        }
        assertTrue(checked >= 100, "Every phase is sampled");
    }
}
