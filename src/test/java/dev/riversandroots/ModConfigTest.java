package dev.riversandroots;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModConfigTest {
    @TempDir
    Path dir;

    @Test
    void missingFileIsCreatedWithDefaults() throws Exception {
        Path path = dir.resolve("riversandroots.json");
        ModConfig config = ModConfig.load(path);
        assertEquals(6, config.reedFishingRadius);
        assertTrue(Files.readString(path).contains("\"reedFishingRadius\": 6"));
    }

    @Test
    void olderFileKeepsPlayerValuesAndGainsNewOptions() throws Exception {
        Path path = dir.resolve("riversandroots.json");
        Files.writeString(path, "{ \"reedFishingRadius\": 9 }");
        ModConfig config = ModConfig.load(path);
        assertEquals(9, config.reedFishingRadius, "the player's value is kept");
        String written = Files.readString(path);
        assertTrue(written.contains("\"reedFishingRadius\": 9"), "the player's value is written back");
        assertTrue(written.contains("\"beaverLocalPopulationCap\""), "options added later appear in the file");
    }

    @Test
    void completeFileIsNotRewritten() throws Exception {
        Path path = dir.resolve("riversandroots.json");
        ModConfig.load(path);
        String complete = Files.readString(path).replace("\"reedFishingRadius\": 6", "\"reedFishingRadius\": 7");
        Files.writeString(path, complete);
        ModConfig.load(path);
        assertEquals(complete, Files.readString(path), "a file with every option is left exactly as written");
    }

    @Test
    void unreadableFileIsPreservedAndDefaultsUsed() throws Exception {
        Path path = dir.resolve("riversandroots.json");
        Files.writeString(path, "{ not json");
        ModConfig config = ModConfig.load(path);
        assertEquals(6, config.reedFishingRadius);
        assertEquals("{ not json", Files.readString(path));
    }
}
