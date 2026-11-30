package dev.riversandroots.sound;

import static dev.riversandroots.sound.WildlifeAnimationAudio.Cue.*;
import static dev.riversandroots.sound.WildlifeAnimationAudio.Species.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.animation.HeronAnimation;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.vole.WaterVoleEntity;
import org.junit.jupiter.api.Test;

class WildlifeAnimationAudioTest {
    @Test
    void everyRenderedWildlifeStateHasAnAudiblePlanIncludingHeldQuietPoses() {
        for (var kind : WildlifeAnimationAudio.Species.values()) {
            int count =
                    switch (kind) {
                        case HERON -> HeronAnimation.BILL_WIPING + 1;
                        case BEAVER -> BeaverEntity.SLEEPING + 1;
                        case VOLE -> WaterVoleEntity.FLEEING + 1;
                    };
            for (int state = 0; state < count; state++)
                for (boolean wet : new boolean[] {false, true})
                    for (boolean moving : new boolean[] {false, true}) {
                        var cursor = new WildlifeAnimationAudio();
                        long heard = 0;
                        for (int tick = 0; tick < 160; tick++) {
                            long frame = cursor.tick(kind, state, tick, tick, 711, wet, moving, true);
                            assertEquals(
                                    0,
                                    frame & ~WildlifeAnimationAudio.coverage(kind, state),
                                    kind + " state " + state + " emits only its documented physical/pose cues");
                            heard |= frame;
                        }
                        assertNotEquals(0, heard, kind + " state " + state + " has no entirely silent animation");
                    }
        }
    }

    @Test
    void repeatedTicksAndInterruptedActionsCannotReplayContactsFromTheOldAnimation() {
        var cursor = new WildlifeAnimationAudio();
        cursor.tick(HERON, HeronAnimation.BUILDING, 100, 0, 0, false, false, false);
        assertEquals(NEST.bit(), cursor.tick(HERON, HeronAnimation.BUILDING, 113, 13, 0, false, false, false));
        assertEquals(0, cursor.tick(HERON, HeronAnimation.BUILDING, 113, 13, 0, false, false, false));
        for (int tick = 114; tick < 160; tick++) {
            long frame = cursor.tick(HERON, HeronAnimation.IDLE, tick, tick - 114, 0, false, false, false);
            assertEquals(
                    0, frame & NEST.bit(), "An interrupted nest display cannot keep tapping at its old future frames");
        }
    }

    @Test
    void skippedAnimationTimeDoesNotReleaseAQueuedBurstOnReload() {
        var cursor = new WildlifeAnimationAudio();
        cursor.tick(HERON, HeronAnimation.BUILDING, 10, 0, 0, false, false, false);
        assertEquals(0, cursor.tick(HERON, HeronAnimation.BUILDING, 69, 59, 0, false, false, false));
        assertEquals(0, cursor.tick(HERON, HeronAnimation.BUILDING, 70, 60, 0, false, false, false));
        var restored = new WildlifeAnimationAudio();
        assertEquals(0, restored.tick(HERON, HeronAnimation.BUILDING, 500, 59, 0, false, false, false));
    }

    @Test
    void FlightAudioFollowsFastPowerStrokesAndStopsFlappingDuringTheVisibleGlide() {
        for (int state : new int[] {HeronAnimation.TAKEOFF, HeronAnimation.LANDING}) {
            var cursor = new WildlifeAnimationAudio();
            int flaps = 0;
            for (int tick = 0; tick < 20; tick++)
                if ((cursor.tick(HERON, state, tick, tick, 0, false, true, false) & FLAP.bit()) != 0) flaps++;
            assertEquals(3, flaps, "The six-tick power strokes have three audible beats during this transition");
        }
        var cruise = new WildlifeAnimationAudio();
        int flaps = 0;
        for (int tick = 0; tick < 160; tick++) {
            long frame = cruise.tick(HERON, HeronAnimation.FLYING, tick, tick, 0, false, true, false);
            if ((frame & FLAP.bit()) != 0) flaps++;
            if (tick >= 88 && tick <= 137)
                assertEquals(0, frame & FLAP.bit(), "Level gliding has no fictitious wingbeat");
        }
        assertTrue(flaps >= 3 && flaps <= 5, "Cruise beats are slower and include a real quiet glide");
    }

    @Test
    void MealsUseSpacedCrunchesAndStopImmediatelyWhenTheAnimalPicksUpItsFoodAgain() {
        var beaver = new WildlifeAnimationAudio();
        int last = -100, count = 0;
        for (int tick = 0; tick < 160; tick++) {
            int state = tick < 125 ? BeaverEntity.EATING : BeaverEntity.CARRYING_FOOD;
            long frame = beaver.tick(BEAVER, state, tick, -1, 0, false, tick >= 125, false);
            if ((frame & EAT.bit()) != 0) {
                assertTrue(tick - last >= 40);
                last = tick;
                count++;
                assertTrue(tick < 125, "Carrying food never continues the seated chewing sound");
            }
        }
        assertEquals(4, count);
        var vole = new WildlifeAnimationAudio();
        last = -100;
        for (int tick = 0; tick < 120; tick++)
            if ((vole.tick(VOLE, WaterVoleEntity.NIBBLING, tick, tick, 0, false, false, false) & NIBBLE.bit()) != 0) {
                assertTrue(tick - last >= 36);
                last = tick;
            }
    }

    @Test
    void NativeWaterContactsAndPosePaddlingShareOneCooldown() {
        var cursor = new WildlifeAnimationAudio();
        assertTrue(cursor.claim(SWIM, 100));
        assertEquals(0, cursor.tick(BEAVER, BeaverEntity.SWIMMING, 100, 0, 0, true, true, false));
        assertFalse(cursor.claim(SWIM, 119));
        assertTrue(cursor.claim(SWIM, 120));
        assertTrue(cursor.claim(STEP, 120), "A separate dry contact does not inherit the long water clip's timer");
    }

    @Test
    void MotionRejectsSpawnsTeleportsAndVerticalWaterBobbing() {
        var cursor = new WildlifeAnimationAudio();
        assertFalse(cursor.moved(1, 2, 3));
        assertTrue(cursor.moved(1.03, 2, 3));
        assertFalse(cursor.moved(1.03, 2.06, 3));
        assertFalse(cursor.moved(200, 2.06, 300));
        assertTrue(cursor.moved(200.03, 2.06, 300));
        assertFalse(cursor.moved(Double.NaN, 2, 3));
        assertFalse(cursor.moved(1, 2, 3));
    }

    @Test
    void LongSleepAndShelterKeepBreathingWithoutBusySoundsOrPerFrameSpam() {
        for (var kind : new WildlifeAnimationAudio.Species[] {HERON, BEAVER, VOLE}) {
            int state =
                    switch (kind) {
                        case HERON -> HeronAnimation.SLEEPING;
                        case BEAVER -> BeaverEntity.SLEEPING;
                        case VOLE -> WaterVoleEntity.HIDING;
                    };
            var cursor = new WildlifeAnimationAudio();
            int audibleFrames = 0, breaths = 0;
            for (int tick = 0; tick < 6000; tick++) {
                long frame = cursor.tick(kind, state, tick, tick, 0, false, false, false);
                if (frame != 0) audibleFrames++;
                if ((frame & BREATH.bit()) != 0) breaths++;
                assertEquals(0, frame & (GNAW.bit() | EAT.bit() | NIBBLE.bit() | FLAP.bit() | DIG.bit()));
            }
            assertTrue(breaths > 20 && audibleFrames < 120, "Long held poses stay audible but quiet: " + kind);
        }
    }

    @Test
    void RewindingAnEntityClockCannotLeaveAStaleLongAudioCooldown() {
        var cursor = new WildlifeAnimationAudio();
        assertTrue(cursor.claim(RUSTLE, 1000));
        cursor.tick(BEAVER, BeaverEntity.RESTING, 1001, -1, 0, false, false, false);
        assertEquals(RUSTLE.bit(), cursor.tick(BEAVER, BeaverEntity.RESTING, 0, -1, 0, false, false, false));
    }
}
