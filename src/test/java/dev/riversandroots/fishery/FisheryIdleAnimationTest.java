package dev.riversandroots.fishery;

import static dev.riversandroots.fishery.FisheryIdleAnimation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class FisheryIdleAnimationTest {
    private static final UUID WORKER = new UUID(0x1234_5678_9ABCL, 0x0FED_CBA9_8765L);

    @Test
    void everyGestureStartsAndEndsInTheOrdinaryStandingPose() {
        for (int fidget = FIRST; fidget <= LAST; fidget++)
            for (int variant = 0; variant < 4; variant++) {
                int duration = duration(fidget, variant);
                assertTrue(duration > 40 && duration < SLOT - 24, "A gesture fits inside its slot");
                for (float at : new float[] {0, duration}) {
                    var pose = pose(fidget, variant, at, duration);
                    assertEquals(0, pose.weight(), 1e-4);
                    assertEquals(0, pose.leftArmPitch(), 1e-3);
                    assertEquals(0, pose.rightArmPitch(), 1e-3);
                    assertEquals(-8, pose.leftArmRoll(), 1e-3);
                    assertEquals(8, pose.rightArmRoll(), 1e-3);
                    assertEquals(0, pose.headPitch(), 1e-3);
                    assertEquals(0, pose.rightLegLift(), 1e-3);
                    assertFalse(pose.folded());
                }
            }
        assertEquals(Pose.REST, pose(NONE, 0, 10, 50));
    }

    @Test
    void gesturesAreDistinctAndMoveSmoothlyWithoutSnapping() {
        var middles = new HashSet<Pose>();
        for (int fidget = FIRST; fidget <= LAST; fidget++)
            for (int variant = 0; variant < 4; variant++) {
                int duration = duration(fidget, variant);
                if (variant == 0) middles.add(pose(fidget, variant, duration * .4F, duration));
                for (float t = 0; t < duration; t += .25F) {
                    var a = pose(fidget, variant, t, duration);
                    var b = pose(fidget, variant, t + .25F, duration);
                    for (float[] pair : new float[][] {
                        {a.leftArmPitch(), b.leftArmPitch()},
                        {a.rightArmPitch(), b.rightArmPitch()},
                        {a.leftArmRoll(), b.leftArmRoll()},
                        {a.rightArmRoll(), b.rightArmRoll()},
                        {a.headPitch(), b.headPitch()},
                        {a.headYaw(), b.headYaw()},
                        {a.rightLegPitch(), b.rightLegPitch()},
                        {a.yaw(), b.yaw()}
                    }) {
                        assertTrue(Float.isFinite(pair[0]));
                        assertTrue(
                                Math.abs(pair[0] - pair[1]) < 8,
                                "Gesture " + fidget + " moves smoothly at " + t + ": " + pair[0] + " → " + pair[1]);
                    }
                    assertTrue(a.eyelids() >= 0 && a.eyelids() <= 1);
                }
                assertEquals(0, pose(fidget, variant, Float.NaN, duration).weight(), 1e-4);
            }
        assertEquals(LAST - FIRST + 1, middles.size(), "No two gestures share a pose");
    }

    @Test
    void theRequestedGesturesLookTheirPart() {
        var lookout = pose(LOOKOUT, 0, 40, duration(LOOKOUT, 0));
        assertTrue(lookout.rightArmPitch() > 120, "A hand is raised to the brim to shade the eyes");
        assertTrue(Math.abs(lookout.leftArmPitch()) < 20, "The other arm stays down");
        var peer = pose(PEER, 0, 18, duration(PEER, 0));
        assertTrue(peer.leftArmPitch() < -20 && peer.rightArmPitch() < -20, "Hands go behind the back");
        assertTrue(Math.abs(pose(PEER, 0, 30, duration(PEER, 0)).headYaw()) > 25, "Peering looks well aside");
        boolean tapped = false;
        for (float t = 14; t < 80; t += 1)
            tapped |= pose(FOOT_TAP, 0, t, duration(FOOT_TAP, 0)).rightLegLift() > .5F;
        assertTrue(tapped, "A foot lifts to tap");
        assertTrue(pose(FOOT_TAP, 0, 40, duration(FOOT_TAP, 0)).folded(), "Foot tapping goes with folded arms");
        assertTrue(pose(ARMS_CROSSED, 0, 40, duration(ARMS_CROSSED, 0)).folded());
        var yawn = pose(YAWN, 0, 30, duration(YAWN, 0));
        assertTrue(yawn.leftArmPitch() > 140 && yawn.rightArmPitch() > 140, "Both arms go up in a yawn");
        assertTrue(yawn.eyelids() > .9F && yawn.headPitch() > 10, "Eyes shut, head back");
        var doze = pose(DOZE, 0, 82, duration(DOZE, 0));
        assertTrue(doze.headPitch() < -10 && doze.eyelids() > .6F, "Dozing droops the head and eyes");
        assertTrue(pose(DOZE, 0, 112, duration(DOZE, 0)).eyelids() < .05F, "Then it is wide awake");
    }

    @Test
    void oddVariantsMirrorTheLeadingArmAndLeg() {
        for (int fidget = FIRST; fidget <= LAST; fidget++) {
            int duration = duration(fidget, 0);
            if (duration(fidget, 1) != duration) continue;
            for (float t = 0; t < duration; t += 3) {
                var right = pose(fidget, 0, t, duration);
                var left = pose(fidget, 1, t, duration);
                assertEquals(right.rightArmPitch(), left.leftArmPitch(), 1e-3);
                assertEquals(right.rightArmRoll(), -left.leftArmRoll(), 1e-3);
                assertEquals(right.rightLegLift(), left.leftLegLift(), 1e-3);
            }
        }
    }

    @Test
    void theSwayingGestureWhistlesTwoPhrasesThatFitWhileTheNotesRise() {
        // The whistle clips run just under two seconds, 32 to 35 ticks.
        int phrase = 36;
        for (int variant = 0; variant < 4; variant++) {
            int duration = duration(HUM, variant), whistles = 0, last = -1000;
            boolean noteDuringPhrase = false;
            for (int t = 0; t < duration; t++) {
                if (cue(HUM, variant, t) == CUE_WHISTLE) {
                    whistles++;
                    assertTrue(t - last >= phrase, "Phrases never overlap");
                    assertTrue(t + phrase <= duration, "A phrase ends before the gesture does");
                    for (int n = t; n < t + phrase; n++) noteDuringPhrase |= humNote(HUM, n);
                    last = t;
                }
                assertNotEquals(CUE_HUM, cue(HUM, variant, t), "Swaying whistles rather than hums");
            }
            assertEquals(2, whistles, "Two whistled phrases");
            assertTrue(noteDuringPhrase, "Music notes rise while it whistles");
        }
    }

    @Test
    void everyGestureHasASoundBeatInsideIt() {
        for (int fidget = FIRST; fidget <= LAST; fidget++)
            for (int variant = 0; variant < 4; variant++) {
                int beats = 0, duration = duration(fidget, variant);
                for (int t = -5; t < duration + 5; t++) {
                    int cue = cue(fidget, variant, t);
                    if (cue == CUE_NONE) continue;
                    assertTrue(t >= 0 && t < duration);
                    beats++;
                }
                assertTrue(beats > 0, "Gesture " + fidget + " is heard as well as seen");
                assertTrue(beats <= 12, "Idle sounds stay sparse");
            }
        int taps = 0;
        for (int t = 0; t < duration(FOOT_TAP, 0); t++) if (cue(FOOT_TAP, 0, t) == CUE_TAP) taps++;
        assertTrue(taps >= 8, "Each tap is heard");
        assertEquals(CUE_NONE, cue(NONE, 0, 5));
    }

    @Test
    void plansAreDeterministicAndFitTheirSlot() {
        for (long slot = 0; slot < 500; slot++) {
            var a = plan(WORKER, slot, FisheryCrewPersonality.STORYTELLER, false, false);
            assertEquals(a, plan(WORKER, slot, FisheryCrewPersonality.STORYTELLER, false, false));
            if (a.fidget() == NONE) continue;
            assertEquals(duration(a.fidget(), a.variant()), a.duration());
            assertTrue(a.start() >= 12 && a.start() + a.duration() <= SLOT - 12);
        }
    }

    @Test
    void contextDecidesSunAndRainGestures() {
        for (var personality : FisheryCrewPersonality.values()) {
            assertEquals(0, weight(LOOKOUT, personality, true, false), "No shading the eyes at night");
            assertTrue(weight(LOOKOUT, personality, false, false) > 0);
            assertEquals(0, weight(CHECK_RAIN, personality, false, false), "No feeling for rain on a dry day");
            assertTrue(weight(CHECK_RAIN, personality, false, true) > 0);
            assertTrue(weight(DOZE, personality, true, false) > weight(DOZE, personality, false, false));
        }
        assertTrue(night(18000) && night(13000) && !night(6000) && !night(24000 + 1000) && night(-6000));
    }

    @Test
    void personalitiesLeanTowardTheirOwnHabitsButStillDoEverything() {
        Map<FisheryCrewPersonality, int[]> counts = new HashMap<>();
        for (var personality : FisheryCrewPersonality.values()) {
            int[] seen = new int[LAST + 1];
            for (int worker = 0; worker < 40; worker++) {
                UUID id = new UUID(worker * 7919L, worker * 104729L + 3);
                for (long slot = 0; slot < 200; slot++)
                    seen[
                            plan(id, slot, personality, slot % 3 == 0, slot % 5 == 0)
                                    .fidget()]++;
            }
            for (int fidget = FIRST; fidget <= LAST; fidget++)
                assertTrue(seen[fidget] > 0, personality + " sometimes does gesture " + fidget);
            assertTrue(seen[NONE] > 0, personality + " sometimes just stands still");
            counts.put(personality, seen);
        }
        var grumbler = counts.get(FisheryCrewPersonality.GRUMBLER);
        var shy = counts.get(FisheryCrewPersonality.SHY);
        var showOff = counts.get(FisheryCrewPersonality.SHOW_OFF);
        assertTrue(grumbler[FOOT_TAP] + grumbler[ARMS_CROSSED] > 2 * (shy[FOOT_TAP] + shy[ARMS_CROSSED]));
        assertTrue(shy[TWIDDLE] > 3 * showOff[TWIDDLE]);
        assertTrue(showOff[NONE] < shy[NONE], "Show-offs fidget more often than shy greeters");
    }

    @Test
    void onlyASettledWorkerStartsAGestureAndAnInterruptedOneFadesOut() {
        var personality = FisheryCrewPersonality.SHOW_OFF;
        long slot = 0;
        Plan plan = Plan.NONE;
        while (plan.fidget() == NONE) plan = plan(WORKER, ++slot, personality, false, false);
        long slotStart = slot * SLOT - phase(WORKER), due = slotStart + plan.start();

        var settled = new Clock();
        for (long t = due - SETTLE - 5; t <= due + 10; t++)
            settled.tick(WORKER, t, true, personality, 6000, false, true);
        var moment = settled.moment(WORKER, due + 10, 0);
        assertEquals(plan.fidget(), moment.fidget(), "A worker idle since before the gesture was due plays it");
        assertEquals(10, moment.elapsed(), 1e-4);
        assertEquals(1, settled.blend(1), 1e-4);

        var late = new Clock();
        for (long t = due - 5; t <= due + 10; t++) late.tick(WORKER, t, true, personality, 6000, false, true);
        assertFalse(late.moment(WORKER, due + 10, 0).active(), "A worker that only just stopped stays still");

        // Called to work part-way: the client keeps the same gesture while it fades out over a few ticks.
        settled.tick(WORKER, due + 11, false, personality, 6000, false, true);
        assertTrue(settled.moment(WORKER, due + 11, 0).active());
        assertTrue(settled.blend(1) < 1 && settled.blend(1) > 0);
        for (long t = due + 12; t < due + 20; t++) settled.tick(WORKER, t, false, personality, 6000, false, true);
        assertEquals(0, settled.blend(1), 1e-4);
        assertFalse(settled.moment(WORKER, due + 20, 0).active());

        // The server has no fade: work stops the gesture and its sounds at once.
        var server = new Clock();
        for (long t = due - SETTLE - 5; t <= due + 10; t++)
            server.tick(WORKER, t, true, personality, 6000, false, false);
        server.tick(WORKER, due + 11, false, personality, 6000, false, false);
        assertFalse(server.moment(WORKER, due + 11, 0).active());
    }

    @Test
    void eyesBlinkBrieflyEveryFewSeconds() {
        int shut = 0, blinks = 0;
        boolean wasShut = false;
        for (float t = 0; t < 900; t += 1) {
            float lid = blink(WORKER, t);
            assertTrue(lid >= 0 && lid <= 1);
            boolean isShut = lid > .5F;
            if (isShut) shut++;
            if (isShut && !wasShut) blinks++;
            wasShut = isShut;
        }
        assertTrue(Math.abs(blinks - 10) <= 1, "About one blink every 4.5 seconds: " + blinks);
        assertTrue(shut < 40, "Eyes are open nearly all the time");
        assertEquals(0, blink(WORKER, Float.NaN));
    }
}
