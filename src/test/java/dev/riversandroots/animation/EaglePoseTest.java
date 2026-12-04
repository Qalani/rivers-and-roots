package dev.riversandroots.animation;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class EaglePoseTest {
    static final Map<String, EaglePose.Input> SAMPLES = new LinkedHashMap<>();

    static {
        SAMPLES.put("perched", new EaglePose.Input(0, 0, 0, 0, 0, 0, 0, 0, 0, 20));
        SAMPLES.put("feeding", new EaglePose.Input(0, 0, 1, 0, 0, 0, 0, 0, 0, 3.5F));
        SAMPLES.put("gliding", new EaglePose.Input(1, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        SAMPLES.put("banking", new EaglePose.Input(1, 0, 0, 0, 0, -.45F, 0, 0, 5, 0));
        SAMPLES.put("downstroke", new EaglePose.Input(1, 0, 0, 1, 1.57F, 0, 0, 0, -10, 0));
        SAMPLES.put("upstroke", new EaglePose.Input(1, 0, 0, 1, -1.57F, 0, 0, 0, -10, 0));
        SAMPLES.put("stoop", new EaglePose.Input(1, 1, 0, 0, 0, 0, 0, 0, 45, 0));
        SAMPLES.put("half_landed", new EaglePose.Input(.5F, 0, 0, .6F, .5F, 0, 0, 0, 0, 0));
    }

    @Test
    void everyPoseIsFiniteAndTheRightSideMirrorsTheLeft() {
        for (var sample : SAMPLES.entrySet()) {
            float[][] pose = EaglePose.pose(sample.getValue());
            for (float[] part : pose) {
                for (float value : part) assertTrue(Float.isFinite(value), sample.getKey());
                float[] right = EaglePose.mirror(part);
                assertEquals(part[EaglePose.PITCH], right[EaglePose.PITCH]);
                assertEquals(-part[EaglePose.YAW], right[EaglePose.YAW]);
                assertEquals(-part[EaglePose.ROLL], right[EaglePose.ROLL]);
            }
        }
    }

    @Test
    void wingsFoldOnThePerchAndSpreadInTheAir() {
        float[][] perched = EaglePose.pose(SAMPLES.get("perched")), gliding = EaglePose.pose(SAMPLES.get("gliding"));
        int wing = EaglePose.Part.WING.ordinal(), hand = EaglePose.Part.HAND.ordinal();
        assertTrue(Math.abs(perched[wing][EaglePose.YAW]) > 1.2, "Folded, the wing points back along the body");
        assertTrue(perched[hand][EaglePose.X] < -6, "and the hand slides in over it");
        assertTrue(Math.abs(gliding[wing][EaglePose.YAW]) < .05, "Gliding, the wings are spread straight out");
        assertTrue(Math.abs(gliding[wing][EaglePose.ROLL]) < .1, "and held flat, as white-tailed eagles soar");
        assertTrue(gliding[EaglePose.Part.FINGERS.ordinal()][EaglePose.ROLL] < 0, "with the fingers turned up");
        float[][] down = EaglePose.pose(SAMPLES.get("downstroke")), up = EaglePose.pose(SAMPLES.get("upstroke"));
        assertTrue(down[wing][EaglePose.ROLL] - up[wing][EaglePose.ROLL] > .8, "A climbing beat is slow and deep");
        float[][] stoop = EaglePose.pose(SAMPLES.get("stoop"));
        assertTrue(stoop[wing][EaglePose.YAW] < -.7, "In a stoop the wings sweep back");
        assertTrue(stoop[EaglePose.Part.LEG.ordinal()][EaglePose.PITCH] < 0, "and the talons reach forward");
    }

    /** Writes the sample poses where art previews can read them: build/eagle-poses.json. */
    @Test
    void samplesForPreviews() throws Exception {
        StringBuilder json = new StringBuilder("{\n");
        int n = 0;
        for (var sample : SAMPLES.entrySet()) {
            float[][] pose = EaglePose.pose(sample.getValue());
            json.append("  \"").append(sample.getKey()).append("\": {");
            for (EaglePose.Part part : EaglePose.Part.values()) {
                float[] p = pose[part.ordinal()];
                json.append('"').append(part.name().toLowerCase()).append("\": [");
                for (int i = 0; i < 6; i++) json.append(i > 0 ? ", " : "").append(p[i]);
                json.append(part.ordinal() + 1 < pose.length ? "], " : "]");
            }
            json.append(++n < SAMPLES.size() ? "},\n" : "}\n");
        }
        Path out = Path.of("build/eagle-poses.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json.append("}\n").toString());
    }
}
