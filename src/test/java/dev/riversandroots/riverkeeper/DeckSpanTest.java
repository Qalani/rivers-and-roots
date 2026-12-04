package dev.riversandroots.riverkeeper;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

final class DeckSpanTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/riversandroots");

    @Test
    void everyArchAndBracketWithinReachHasACellForEachPartOfItsRib() {
        for (boolean bracket : new boolean[] {false, true})
            for (int deep = 1; deep <= DeckSpan.MAX_SPAN; deep++)
                for (int i = 0; i < deep; i++) {
                    int[] column = DeckSpan.column(i, deep, bracket);
                    assertTrue(column.length <= DeckSpan.MAX_LEG + 1, "An arch never hangs below the legs' reach");
                    for (int shape : column) assertTrue(shape >= -1 && shape < DeckSpan.shapes());
                }
    }

    @Test
    void neighbouringCellsMeetOnTheSameRibLineSoTheArchIsUnbroken() {
        for (boolean bracket : new boolean[] {false, true})
            for (int deep = 2; deep <= DeckSpan.MAX_SPAN; deep++)
                for (int i = 0; i + 1 < deep; i++) {
                    int[] near = DeckSpan.column(i, deep, bracket), far = DeckSpan.column(i + 1, deep, bracket);
                    for (int k = 0; k < Math.min(near.length, far.length); k++) {
                        int[] left = DeckSpan.chord(near[k]), right = DeckSpan.chord(far[k]);
                        if (left != null && right != null)
                            assertEquals(left[1], right[0], "deep " + deep + " cell " + i + " level " + k);
                    }
                }
    }

    @Test
    void aFullArchIsSymmetricAndRisesToTheDeckAtMidSpan() {
        for (int deep = 1; deep <= DeckSpan.MAX_SPAN; deep++) {
            for (int i = 0; i < deep; i++) {
                int[] here = DeckSpan.column(i, deep, false), mirror = DeckSpan.column(deep - 1 - i, deep, false);
                assertEquals(here.length, mirror.length);
                for (int k = 0; k < here.length; k++) assertEquals(DeckSpan.reversed(mirror[k]), here[k]);
            }
            int[] middle = DeckSpan.column(deep / 2, deep, false);
            int[] top = DeckSpan.chord(middle[0]);
            assertNotNull(top, "The rib crosses the cell right under the deck at mid-span");
            assertTrue(Math.max(top[0], top[1]) >= 12, "and runs up to meet the deck there");
        }
        assertEquals(DeckSpan.MAX_LEG, DeckSpan.rise(DeckSpan.MAX_SPAN, false), 1e-9);
    }

    @Test
    void aBracketDropsFromItsTipBackToTheLegs() {
        for (int deep = 1; deep <= DeckSpan.MAX_SPAN; deep++) {
            assertEquals(0, DeckSpan.depth(deep, deep, true), 1e-9, "The bracket meets the deck at its free end");
            assertTrue(DeckSpan.depth(0, deep, true) > DeckSpan.depth(deep / 2.0, deep, true));
            assertTrue(DeckSpan.depth(0, deep, true) <= DeckSpan.MAX_LEG);
        }
    }

    @Test
    void theBlockstateHasAModelForEveryShapeAlongBothAxes() throws Exception {
        JsonObject variants = JsonParser.parseString(
                        Files.readString(ASSETS.resolve("blockstates/riverkeeper_deck_support.json")))
                .getAsJsonObject()
                .getAsJsonObject("variants");
        assertEquals(2 * DeckSpan.shapes(), variants.size());
        for (String axis : new String[] {"x", "z"})
            for (int shape = 0; shape < DeckSpan.shapes(); shape++) {
                JsonObject variant = variants.getAsJsonObject("axis=" + axis + ",shape=" + shape);
                assertNotNull(variant, axis + " " + shape);
                String model = variant.get("model").getAsString().replace("riversandroots:", "");
                assertTrue(Files.exists(ASSETS.resolve("models/" + model + ".json")), model);
                int[] chord = DeckSpan.chord(shape);
                String expected = shape == DeckSpan.LEG
                        ? "block/riverkeeper_deck_leg"
                        : chord == null
                                ? "block/riverkeeper_deck_web"
                                : "block/riverkeeper_deck_arch_" + name(chord[0]) + "_" + name(chord[1]);
                assertEquals(expected, model, "The art generator's table matches DeckSpan's");
            }
    }

    private static String name(int height) {
        return (height < 0 ? "m" : "") + Math.abs(height);
    }
}
