package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class FisheryAudioTest {
    @Test
    void conversationTurnsStayBriefAndPartnersDoNotSpeakAtTheSameMoment() {
        for (var personality : FisheryCrewPersonality.values()) {
            for (int type = FisherySocialState.WAVE; type <= FisherySocialState.SHOW_CATCH; type++) {
                for (int a = 0; a < 4; a++)
                    for (int b = 0; b < 4; b++) {
                        var first = new ArrayList<Integer>();
                        var reply = new ArrayList<Integer>();
                        for (int tick = 0; tick < 150; tick++) {
                            var one = FisheryCrewAudio.socialCue(
                                    type, FisherySocialState.INITIATOR, a, tick, personality);
                            var two = FisheryCrewAudio.socialCue(
                                    type, FisherySocialState.RESPONDER, b, tick, personality);
                            if (one != null) first.add(tick);
                            if (two != null) reply.add(tick);
                            assertTrue(
                                    one == null || two == null,
                                    "A paired gesture gives each worker a separate speaking turn");
                        }
                        assertTrue(
                                !first.isEmpty() && !reply.isEmpty(),
                                "Every variant gives both visible participants a vocal response");
                        assertTrue(
                                first.size() <= 2 && reply.size() <= 1,
                                "A scene has at most three short phrases in total");
                        for (int one : first)
                            for (int two : reply)
                                assertTrue(
                                        Math.abs(one - two) >= 26,
                                        "Short voice samples have time to finish before the other worker answers");
                        for (int tick : first) assertTrue(tick < FisherySocialState.duration(type, a));
                        for (int tick : reply) assertTrue(tick < FisherySocialState.duration(type, b));
                    }
            }
        }
    }

    @Test
    void doorwayAndCompanyGesturesVoiceEachCoglingInTurn() {
        for (var personality : FisheryCrewPersonality.values())
            for (int type = FisherySocialState.MAKE_WAY; type <= FisherySocialState.LAST; type++) {
                boolean paired = FisherySocialState.contact(type) || type == FisherySocialState.SQUABBLE;
                for (int a = 0; a < 4; a++)
                    for (int b = 0; b < 4; b++) {
                        var first = new ArrayList<Integer>();
                        var reply = new ArrayList<Integer>();
                        for (int tick = 0; tick < 150; tick++) {
                            var one = FisheryCrewAudio.socialCue(
                                    type, FisherySocialState.INITIATOR, a, tick, personality);
                            var two = FisheryCrewAudio.socialCue(
                                    type, FisherySocialState.RESPONDER, b, tick, personality);
                            if (one != null) first.add(tick);
                            if (two != null) reply.add(tick);
                        }
                        String scene = "type " + type + " variants " + a + "/" + b;
                        assertFalse(first.isEmpty(), "The Cogling who starts it speaks: " + scene);
                        if (paired) assertFalse(reply.isEmpty(), "Its partner answers: " + scene);
                        assertTrue(first.size() <= 2 && reply.size() <= 1, "Three short phrases at most: " + scene);
                        for (int one : first)
                            for (int two : reply)
                                assertTrue(Math.abs(one - two) >= 24, "Turns do not overlap: " + scene);
                        for (int tick : first) assertTrue(tick < FisherySocialState.duration(type, a), scene);
                        for (int tick : reply) assertTrue(tick < FisherySocialState.duration(type, b), scene);
                    }
            }
        for (int type = FisherySocialState.MAKE_WAY; type <= FisherySocialState.LAST; type++)
            for (int role = 0; role < 2; role++)
                for (int variant = 0; variant < 4; variant++) {
                    int beat = FisheryCrewAudio.gestureTick(type, role, variant);
                    assertTrue(beat > 0 && beat < FisherySocialState.duration(type, variant));
                }
        // Rock, paper, scissors: the winner cheers, a loser grumbles.
        assertEquals(
                FisheryCrewAudio.Cue.CHEER,
                FisheryCrewAudio.socialCue(
                        FisherySocialState.HAND_GAME,
                        FisherySocialState.INITIATOR,
                        2,
                        FisheryCrewAudio.HAND_GAME_RESULT,
                        FisheryCrewPersonality.SHY));
        assertEquals(
                FisheryCrewAudio.Cue.GRUMBLE,
                FisheryCrewAudio.socialCue(
                        FisherySocialState.HAND_GAME,
                        FisherySocialState.RESPONDER,
                        1,
                        FisheryCrewAudio.HAND_GAME_RESULT + 26,
                        FisheryCrewPersonality.SHY));
    }

    @Test
    void allGesturesHaveMaterialCuesAndHandoffsReserveAcknowledgementForPhysicalContact() {
        for (int tick = 0; tick < 150; tick++)
            for (var personality : FisheryCrewPersonality.values()) {
                assertNull(FisheryCrewAudio.socialCue(FisherySocialState.NONE, 0, 0, tick, personality));
                assertNull(
                        FisheryCrewAudio.socialCue(FisherySocialState.HANDOFF, 0, 0, tick, personality),
                        "A handoff is voiced only when real cargo changes hands, not from its looping pose");
            }
        for (int type = FisherySocialState.WAVE; type <= FisherySocialState.SHOW_CATCH; type++)
            for (int role = 0; role < 2; role++)
                for (int variant = 0; variant < 4; variant++) {
                    int beat = FisheryCrewAudio.gestureTick(type, role, variant);
                    assertTrue(
                            beat > 0 && beat < FisherySocialState.duration(type, variant),
                            "Every visible gesture has its own in-animation clothing/hat movement sound");
                }
        assertEquals(
                FisheryCrewAudio.Cue.GREETING,
                FisheryCrewAudio.socialCue(
                        FisherySocialState.NOD, FisherySocialState.RESPONDER, 0, 33, FisheryCrewPersonality.SHY));
        assertEquals(
                FisheryCrewAudio.Cue.GREETING,
                FisheryCrewAudio.socialCue(FisherySocialState.HAT_TIP, 0, 2, 6, FisheryCrewPersonality.SHY));
        assertEquals(
                FisheryCrewAudio.Cue.GRUMBLE,
                FisheryCrewAudio.socialCue(FisherySocialState.BANTER, 0, 0, 4, FisheryCrewPersonality.GRUMBLER));
        assertEquals(
                FisheryCrewAudio.Cue.CHEER,
                FisheryCrewAudio.socialCue(FisherySocialState.SHOW_CATCH, 0, 0, 4, FisheryCrewPersonality.SHOW_OFF));
        assertNull(FisheryCrewAudio.socialCue(FisherySocialState.CHAT, 0, 0, 65, FisheryCrewPersonality.SHY));
        assertEquals(
                FisheryCrewAudio.Cue.CHAT,
                FisheryCrewAudio.socialCue(FisherySocialState.CHAT, 0, 0, 65, FisheryCrewPersonality.STORYTELLER));
    }

    @Test
    void voiceCooldownSuppressesRepeatedClicksWithoutBlockingAnotherWorker() {
        var first = new FisheryCrewAudio.VoiceGate();
        var second = new FisheryCrewAudio.VoiceGate();
        assertTrue(first.claim(false));
        for (int n = 0; n < 100; n++) assertFalse(first.claim(false));
        assertTrue(second.claim(false), "Each worker owns a small independent gate");
        for (int n = 0; n < 24; n++) first.tick();
        assertFalse(first.claim(false));
        first.tick();
        assertTrue(first.claim(false));
        assertTrue(first.claim(true), "An actual sudden collision can interrupt a calm greeting");
        assertFalse(first.claim(false), "The interruption also restarts the gate");
    }

    @Test
    void stableIdentityMakesVariedVoicesWithoutAnySavedRandomStream() {
        var voices = new HashSet<Float>();
        var offsets = new HashSet<Integer>();
        for (int n = 0; n < 200; n++) {
            UUID identity = new UUID(12345, n);
            for (var personality : FisheryCrewPersonality.values()) {
                float pitch = FisheryCrewAudio.voicePitch(identity, personality);
                assertEquals(pitch, FisheryCrewAudio.voicePitch(UUID.fromString(identity.toString()), personality));
                assertTrue(pitch >= .85F && pitch <= 1.17F);
                voices.add(pitch);
            }
            offsets.add(FisheryCrewAudio.variation(identity, 0, 400));
            for (int tick = 0; tick < 300; tick++) {
                int interval = 28 + FisheryCrewAudio.variation(identity, tick, 14);
                assertTrue(interval >= 28 && interval <= 41);
            }
        }
        assertTrue(
                voices.size() > 100 && offsets.size() > 100,
                "A newly spawned fleet does not share one voice or ambient offset");
    }

    @Test
    void paddleSamplesRequireRealWaterTravelAndIgnoreMooringFishingCollisionsAndTeleports() {
        assertTrue(FisheryCrewAudio.paddling(.055 * .055, true, false, false, false));
        assertFalse(FisheryCrewAudio.paddling(0, true, false, false, false));
        assertFalse(
                FisheryCrewAudio.paddling(.001 * .001, true, false, false, false),
                "Tiny decorative drift is inaudible");
        assertFalse(FisheryCrewAudio.paddling(.003, false, false, false, false));
        assertFalse(FisheryCrewAudio.paddling(.003, true, true, false, false));
        assertFalse(FisheryCrewAudio.paddling(.003, true, false, true, false));
        assertFalse(FisheryCrewAudio.paddling(.003, true, false, false, true));
        assertFalse(
                FisheryCrewAudio.paddling(4, true, false, false, false),
                "A restored/repositioned hull cannot play a travelling sample");
        assertFalse(FisheryCrewAudio.paddling(Double.NaN, true, false, false, false));
        assertFalse(FisheryCrewAudio.paddling(Double.POSITIVE_INFINITY, true, false, false, false));
    }

    @Test
    void handoverSoundsTrackContactOnlyOnceAndCoverBothActorsInEveryVariant() {
        for (int variant = 0; variant < 4; variant++)
            for (int role = 0; role < 2; role++) {
                var clock = new FisheryCrewAudio.HandoverClock();
                int combined = 0, transfers = 0;
                for (int tick = 0; tick <= FisherySocialState.HANDOFF_DURATION; tick++) {
                    boolean transferred = tick >= FisherySocialState.HANDOFF_CONTACT_TICK;
                    int cues = clock.advance(role, variant, tick, transferred);
                    combined |= cues;
                    if ((cues & FisheryCrewAudio.HandoverClock.TRANSFER) != 0) transfers++;
                    assertEquals(
                            0,
                            clock.advance(role, variant, tick, transferred),
                            "The shared clock may publish a pose twice without duplicate audio");
                    if (tick < FisherySocialState.HANDOFF_CONTACT_TICK)
                        assertEquals(
                                0,
                                cues & FisheryCrewAudio.HandoverClock.TRANSFER,
                                "Offering hands cannot sound as though the fish has already moved");
                }
                assertNotEquals(0, combined & FisheryCrewAudio.HandoverClock.RUSTLE);
                assertEquals(role == FisherySocialState.RESPONDER ? 1 : 0, transfers);
                if (role == FisherySocialState.INITIATOR) {
                    assertNotEquals(0, combined & FisheryCrewAudio.HandoverClock.OFFER);
                    assertNotEquals(0, combined & FisheryCrewAudio.HandoverClock.ACKNOWLEDGE);
                }
            }
    }

    @Test
    void interruptedAndReloadedHandoffsNeverInventOrReplayAReceivedFish() {
        var clock = new FisheryCrewAudio.HandoverClock();
        for (int tick = 0; tick <= FisherySocialState.HANDOFF_DURATION; tick++)
            assertEquals(
                    0,
                    clock.advance(FisherySocialState.RESPONDER, 2, tick, false)
                            & FisheryCrewAudio.HandoverClock.TRANSFER);
        clock.restore(40, true);
        for (int tick = 40; tick <= FisherySocialState.HANDOFF_DURATION; tick++)
            assertEquals(
                    0,
                    clock.advance(FisherySocialState.RESPONDER, 2, tick, true)
                            & FisheryCrewAudio.HandoverClock.TRANSFER,
                    "Reloading after contact does not replay a new pickup");
        clock.restore(30, false);
        assertEquals(
                FisheryCrewAudio.HandoverClock.TRANSFER,
                clock.advance(FisherySocialState.RESPONDER, 2, 36, true),
                "Reloading before contact still hears the actual future transfer");
    }

    @Test
    void everyCollisionVariantSoundsSurpriseRecoveryAndAnnoyanceWithoutSelfOverlap() {
        var timings = new HashSet<String>();
        for (int variant = 0; variant < 4; variant++) {
            var sequence = new ArrayList<FisheryCrewAudio.Cue>();
            var ticks = new ArrayList<Integer>();
            for (int tick = 0; tick < 68 + variant * 4; tick++) {
                var cue = FisheryCrewAudio.collisionCue(tick, variant);
                if (cue != null) {
                    sequence.add(cue);
                    ticks.add(tick);
                }
            }
            assertEquals(
                    java.util.List.of(
                            FisheryCrewAudio.Cue.SURPRISED, FisheryCrewAudio.Cue.EFFORT, FisheryCrewAudio.Cue.GRUMBLE),
                    sequence);
            assertTrue(
                    ticks.get(0) < 10 && ticks.get(1) >= 18 && ticks.get(1) < 40 && ticks.get(2) >= 40,
                    "Voices occur in the renderer's fall, getting-up and annoyed pose phases");
            assertTrue(ticks.get(1) - ticks.get(0) >= 25 && ticks.get(2) - ticks.get(1) >= 25);
            timings.add(ticks.toString());
        }
        assertEquals(
                4,
                timings.size(),
                "The two independently selected reaction variants do not have one mirrored sound timeline");
    }

    @Test
    void fishingPoseEdgesPlayOneCastOneWaterEntryAndOneRetrievalDespitePausedFrames() {
        var edges = new FisherySkiffAudio.PoseEdges();
        assertEquals(0, edges.observe(18, false, true, false));
        assertEquals(FisherySkiffAudio.PoseEdges.UNMOOR, edges.observe(18, false, false, false));
        assertEquals(FisherySkiffAudio.PoseEdges.CAST, edges.observe(40, false, false, false));
        for (int n = 0; n < 200; n++) assertEquals(0, edges.observe(40, false, false, false));
        assertEquals(FisherySkiffAudio.PoseEdges.BOBBER, edges.observe(66, true, false, false));
        for (int n = 0; n < 200; n++) assertEquals(0, edges.observe(64 + n % 4, true, false, false));
        assertEquals(FisherySkiffAudio.PoseEdges.REEL, edges.observe(66, false, false, false));
        assertEquals(
                0, edges.observe(45, false, false, false), "Later rod lowering cannot play the same retrieval again");
        assertEquals(0, edges.observe(18, false, true, false));
        assertEquals(
                FisherySkiffAudio.PoseEdges.CAST,
                edges.observe(40, false, true, false),
                "The next actual cast rearms normally");
    }

    @Test
    void restoredPosesAndCollisionInterruptionsDoNotReplayFishingOrRopeEvents() {
        var edges = new FisherySkiffAudio.PoseEdges();
        assertEquals(
                0, edges.observe(66, true, false, false), "Loading an already fishing boat does not recast the line");
        assertEquals(0, edges.observe(66, false, false, true), "Falling over is not a fish retrieval");
        assertEquals(
                FisherySkiffAudio.PoseEdges.REEL,
                edges.observe(45, false, false, false),
                "Actually lowering the recovered rod still retrieves it once");
        edges.reset();
        assertEquals(0, edges.observe(45, false, false, false), "Loading halfway through retrieval does not repeat it");
        assertEquals(0, edges.observe(18, false, false, false));
        assertEquals(0, edges.observe(Float.NaN, false, false, false));
        edges.reset();
        assertEquals(0, edges.observe(18, false, true, false));
        assertEquals(
                0, edges.observe(18, false, false, true), "Collision animation cannot sound like deliberate untying");
    }

    @Test
    void footstepAndPennantSoundsUseTheRenderedAnimationClocks() {
        int contacts = 0;
        for (int age = 1; age <= 280; age++) if (FisheryCrewAudio.footContact(age)) contacts++;
        assertEquals(40, contacts, "Alternating feet contact at the same half-cycle as the .45-radian walking legs");
        long identity = 73469201;
        int audible = 0;
        long last = FisherySkiffAudio.pennantCycle(0, identity);
        for (int age = 1; age <= 420; age++) {
            long next = FisherySkiffAudio.pennantCycle(age, identity);
            if (next != last && (next & 1) == 0) audible++;
            last = next;
        }
        assertEquals(3, audible, "Only alternate cloth flutters make a tiny rustle, not every rendered panel or frame");
    }
}
