package dev.riversandroots.restoration.woodland;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The shipped form files match the built-in defaults, and a broken file never replaces a form. */
final class WoodlandFormsTest {
    @ParameterizedTest
    @ValueSource(strings = {"broadleaf", "conifer", "wet", "wood_pasture"})
    void theShippedFileMatchesTheBuiltInForm(String id) throws Exception {
        var path = "/data/riversandroots/habitat_forms/woodland/" + id + ".json";
        try (var reader = new InputStreamReader(
                Objects.requireNonNull(getClass().getResourceAsStream(path), path), StandardCharsets.UTF_8)) {
            assertEquals(
                    WoodlandForms.DEFAULTS.get(id),
                    WoodlandForms.parse(id, reader).orElseThrow());
        }
    }

    @Test
    void thereAreFourBuiltInForms() {
        assertEquals(4, WoodlandForms.DEFAULTS.size());
        assertEquals(12, WoodlandForms.DEFAULTS.get("wood_pasture").connectionGap());
        assertEquals("broadleaf", WoodlandForms.fallback().id());
    }

    @Test
    void anInvalidFileIsRejected() {
        String inverted =
                """
                {"title": "Broken", "biomes": ["minecraft:forest"], "connection_gap": 4,
                 "targets": {"canopy_min": 0.9, "canopy_max": 0.5, "glades": 0.05, "understorey": 0.15,
                   "field_layer": 0.4, "ground_layer": 0.2, "species": 3, "dead_wood": 0.08,
                   "veteran_trees": 0.05, "soft_edges": 0.6}}""";
        assertTrue(WoodlandForms.parse("broken", new StringReader(inverted)).isEmpty());
        assertTrue(WoodlandForms.parse("broken", new StringReader("{\"title\": \"No targets\"}"))
                .isEmpty());
        assertTrue(WoodlandForms.parse("broken", new StringReader("not json")).isEmpty());
    }

    @Test
    void aValidFileReplacesItsFormWithTheFileName() {
        String file =
                """
                {"title": "Temperate rainforest", "biomes": ["#minecraft:is_forest"], "priority": 5,
                 "connection_gap": 6,
                 "targets": {"canopy_min": 0.7, "canopy_max": 0.9, "glades": 0.03, "understorey": 0.25,
                   "field_layer": 0.5, "ground_layer": 0.6, "species": 2, "dead_wood": 0.12,
                   "veteran_trees": 0.08, "soft_edges": 0.5}}""";
        var form = WoodlandForms.parse("rainforest", new StringReader(file)).orElseThrow();
        assertEquals("rainforest", form.id());
        assertEquals(5, form.priority());
        assertEquals(.6, form.targets().groundLayer());
    }
}
