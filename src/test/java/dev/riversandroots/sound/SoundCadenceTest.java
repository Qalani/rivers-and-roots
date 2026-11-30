package dev.riversandroots.sound;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class SoundCadenceTest {
    @Test
    void callsAreBoundedAndNeverCatchUpInABurst() {
        var clock = new SoundCadence();
        var id = new UUID(47, 123);
        int previous = 0, count = 0;
        for (int tick = 0; tick < 10000; tick++)
            if (clock.due(tick, id, 300, 340)) {
                assertTrue(tick - previous >= 300 && tick - previous <= 640);
                assertFalse(clock.due(tick, id, 300, 340), "The same tick cannot replay a call");
                previous = tick;
                count++;
            }
        assertTrue(count > 14 && count < 34);
        assertTrue(clock.due(100000, id, 300, 340));
        assertFalse(clock.due(100001, id, 300, 340), "A long unloaded gap schedules one new interval");
    }

    @Test
    void entityAgesRestartQuietlyAndIdentitiesDesynchronise() {
        var deadlines = new HashSet<Integer>();
        for (int animal = 1; animal <= 32; animal++) {
            var clock = new SoundCadence();
            var id = new UUID(animal * 931L, animal);
            for (int tick = 0; tick <= 640; tick++)
                if (clock.due(tick, id, 300, 340)) {
                    deadlines.add(tick);
                    break;
                }
            assertFalse(clock.due(0, id, 300, 340), "A restarted entity cannot immediately shout");
        }
        assertTrue(deadlines.size() >= 24, "A crowd does not use the same first-call deadline");
    }

    @Test
    void schedulesAndVoicePitchAreStableWithoutGameplayRandom() {
        var id = new UUID(8901, 12345);
        var a = new SoundCadence();
        var b = new SoundCadence();
        var times = new ArrayList<Integer>();
        for (int tick = 0; tick < 10000; tick++) {
            boolean first = a.due(tick, id, 28, 12);
            assertEquals(first, b.due(tick, id, 28, 12));
            if (first) times.add(tick);
        }
        assertTrue(times.size() > 240 && times.size() < 360);
        assertEquals(SoundCadence.pitch(id, 1F), SoundCadence.pitch(id, 1F));
        assertTrue(SoundCadence.pitch(id, 1F) >= .94F && SoundCadence.pitch(id, 1F) <= 1.06F);
    }

    @Test
    void sampleSeedsVaryAcrossResidentsTimesAndEventsWithoutSharedState() {
        var seeds = new HashSet<Long>();
        for (int resident = 1; resident <= 8; resident++)
            for (int tick = 0; tick < 200; tick++)
                for (int event = 0; event < 27; event++) {
                    var id = new UUID(resident * 31L, resident);
                    long seed = SoundCadence.sampleSeed(id, tick, event);
                    assertEquals(seed, SoundCadence.sampleSeed(id, tick, event));
                    assertTrue(seeds.add(seed), "Different audible moments use distinct packet seeds");
                }
    }
}
