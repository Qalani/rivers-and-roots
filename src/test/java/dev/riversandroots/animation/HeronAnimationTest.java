package dev.riversandroots.animation;

import static dev.riversandroots.animation.HeronAnimation.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Regression checks for motion continuity and the foot contacts visible to players. */
final class HeronAnimationTest {
    // The generated adult transform (scale 0.8) places a planted foot exactly on the ground.
    private static final double GROUND_Y = 24.0;
    // Leg geometry from art/heron.bbmodel, repeated here so the kinematics stay independent: the stance offset
    // and scale, the hip joint's height, where the hock and toe joints sit along the shin and tarsus, and the
    // rest angles of the zig-zag leg (shin forward, tarsus back, toes level).
    private static final double ADULT_SCALE = .8, ADULT_OFFSET_Y = 24.0, HIP_Y = -16.095747;
    private static final double SHIN_TO_HOCK = 6.38, TARSUS_TO_TOES = 9.5, HIND_TOE_BACK = .75;
    private static final double SHIN_REST = Math.toRadians(9.5),
            TARSUS_REST = Math.toRadians(-29),
            TOES_REST = Math.toRadians(20),
            HIND_TOE_REST = Math.toRadians(20);
    // The middle front toe and the hind toe in their joints' frames: top y, height, front z, length.
    private static final double[] FRONT_TOE = {-.4, 1, -3, 4}, HIND_TOE = {-.4, 1, .25, 2};
    // Folded wing rest rotation (left wing; the right mirrors yaw and roll) and the eyelid scale that covers
    // the eye, from the same design.
    private static final double WING_REST_PITCH = .803173, WING_REST_YAW = .067105, WING_REST_ROLL = -.031288;
    private static final float EYELID_CLOSED_SCALE = 12.5F;

    private static void assertPoseEquals(Pose a, Pose b) {
        for (int part = 0; part < PART_COUNT; part++) {
            for (int channel = 0; channel < 9; channel++) {
                assertEquals(
                        a.get(part, channel),
                        b.get(part, channel),
                        0.00002F,
                        "Part " + part + " channel " + channel + " snapped at an action boundary");
            }
        }
    }

    @Test
    void fishingSequenceHasNoPoseSnapsAtPhaseBoundaries() {
        // Use nonzero attention, time and a large UUID seed: the base pose must
        // crossfade consistently too, not merely the isolated action tracks.
        int seed = Integer.MAX_VALUE;
        assertPoseEquals(
                sample(SCANNING, SCAN_TICKS, 97, seed, 0, 0, .3F, -.1F, true),
                sample(STRIKING, 0, 97, seed, 0, 0, .3F, -.1F, true));
        assertPoseEquals(
                sample(STRIKING, STRIKE_TICKS, 97, seed, 0, 0, .3F, -.1F, true),
                sample(RECOVERING, 0, 97, seed, 0, 0, .3F, -.1F, true));
        assertPoseEquals(
                sample(SCANNING, SCAN_TICKS, 97, seed, 0, 0, .3F, -.1F, false),
                sample(RECOVERING, 0, 97, seed, 0, 0, .3F, -.1F, false));
    }

    @Test
    void SecondaryActionsAndRecoveryReturnExactlyToTheLiveIdlePose() {
        for (int phase : new int[] {PREENING, STRETCHING, SHAKING, RECOVERING, WATCHING, BILL_WIPING}) {
            for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
                assertPoseEquals(
                        sample(IDLE, 0, 72, seed, 0, 0, .2F, .1F, true),
                        sample(phase, duration(phase), 72, seed, 0, 0, .2F, .1F, true));
                if (phase != RECOVERING) {
                    assertPoseEquals(
                            sample(IDLE, 0, 72, seed, 0, 0, .2F, .1F, true),
                            sample(phase, 0, 72, seed, 0, 0, .2F, .1F, true));
                }
            }
        }
    }

    @Test
    void idleMotionIsVisibleWithLargeUuidSeedsAndLoopsWithoutJumping() {
        Pose a = sample(IDLE, 0, 0, Integer.MAX_VALUE, 0, 0, 0, 0, false);
        float minHeadYaw = a.get(ATLAS, YAW), maxHeadYaw = minHeadYaw;
        for (int time = 1; time <= 160; time++) {
            Pose b = sample(IDLE, 0, time, Integer.MAX_VALUE, 0, 0, 0, 0, false);
            minHeadYaw = Math.min(minHeadYaw, b.get(ATLAS, YAW));
            maxHeadYaw = Math.max(maxHeadYaw, b.get(ATLAS, YAW));
            for (int part = 0; part < PART_COUNT; part++) {
                for (int channel = 0; channel < 9; channel++) assertTrue(Float.isFinite(b.get(part, channel)));
            }
        }
        assertTrue(
                maxHeadYaw - minHeadYaw > .40F,
                "A complete idle cycle should turn the head by more than 23 degrees, independent of its starting heading");
        assertPoseEquals(a, sample(IDLE, 0, 160, Integer.MAX_VALUE, 0, 0, 0, 0, false));
    }

    @Test
    void aLongStormStillHasQuietBreathingHeadMovementAndPlantedFeet() {
        for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
            float minHead = Float.POSITIVE_INFINITY, maxHead = Float.NEGATIVE_INFINITY;
            float minBody = Float.POSITIVE_INFINITY, maxBody = Float.NEGATIVE_INFINITY;
            for (int time = 0; time <= 160; time++) {
                // The synchronized phase clock is deliberately at its long-lived
                // cap; ongoing motion must follow the live animation clock.
                Pose pose = sample(SHELTERING, 6000, time, seed, 0, 0, 0, 0, false);
                minHead = Math.min(minHead, pose.get(ATLAS, YAW));
                maxHead = Math.max(maxHead, pose.get(ATLAS, YAW));
                minBody = Math.min(minBody, pose.get(TRUNK, Y));
                maxBody = Math.max(maxBody, pose.get(TRUNK, Y));
                assertEquals(
                        GROUND_Y,
                        footBottom(pose, HIP_LEFT),
                        .0001,
                        "A quiet shelter shift keeps the left foot planted");
                assertEquals(
                        GROUND_Y,
                        footBottom(pose, HIP_RIGHT),
                        .0001,
                        "A quiet shelter shift keeps the right foot planted");
            }
            assertTrue(
                    maxHead - minHead > .16F,
                    "An alert sheltering bird must not lock its head in one pose throughout the rain");
            assertTrue(maxBody - minBody > .08F, "A long shelter episode must retain gentle visible breathing");
            assertPoseEquals(
                    sample(SHELTERING, 6000, 0, seed, 0, 0, 0, 0, false),
                    sample(SHELTERING, 6000, 160, seed, 0, 0, 0, 0, false));
        }
    }

    @Test
    void lidsCloseAndOpenWhileFeetStayAboveGround() {
        float largestLidScale = 1;
        for (int time = 0; time <= 160; time++) {
            Pose pose = sample(IDLE, 0, time, 0, 0, 0, 0, 0, false);
            largestLidScale = Math.max(largestLidScale, pose.get(EYELID_LEFT, SCALE_Y));
            assertEquals(pose.get(EYELID_LEFT, SCALE_Y), pose.get(EYELID_RIGHT, SCALE_Y));
            assertTrue(pose.get(EYELID_LEFT, SCALE_Y) >= 1
                    && pose.get(EYELID_LEFT, SCALE_Y) <= EYELID_CLOSED_SCALE + .0001);
            assertTrue(footBottom(pose, HIP_LEFT) <= GROUND_Y + .0001);
            assertTrue(footBottom(pose, HIP_RIGHT) <= GROUND_Y + .0001);
        }
        assertTrue(largestLidScale > 12, "The blink must cover the eye at its peak");
        for (float boundary : new float[] {32.0F, 37.6F, 107.2F, 112.8F, 46.4F, 68.8F, 121.6F, 144.0F}) {
            Pose before = sample(IDLE, 0, boundary - .001F, 0, 0, 0, 0, 0, false);
            Pose after = sample(IDLE, 0, boundary + .001F, 0, 0, 0, 0, 0, false);
            assertEquals(
                    before.get(EYELID_LEFT, SCALE_Y),
                    after.get(EYELID_LEFT, SCALE_Y),
                    .001F,
                    "Opening and closing the eyelid should enter and leave continuously");
            assertEquals(
                    footBottom(before, HIP_LEFT),
                    footBottom(after, HIP_LEFT),
                    .001,
                    "A resting foot should lift and settle without a height jump");
            assertEquals(footBottom(before, HIP_RIGHT), footBottom(after, HIP_RIGHT), .001);
        }
    }

    @Test
    void walkingHasPlantedStanceAndAVisibleSwingFoot() {
        for (float phase : new float[] {0, .25F, .50F}) {
            Pose pose = sample(IDLE, 0, 0, 0, phase / .22F, .2F, 0, 0, false);
            assertEquals(
                    GROUND_Y,
                    footBottom(pose, HIP_LEFT),
                    .00002,
                    "The stance foot must meet the ground rather than sink or float");
        }
        Pose swing = sample(IDLE, 0, 0, 0, .8F / .22F, .2F, 0, 0, false);
        assertTrue(footBottom(swing, HIP_LEFT) < GROUND_Y - 1.7, "Swing foot needs a clear lift");
        assertEquals(
                GROUND_Y,
                footBottom(swing, HIP_RIGHT),
                .00002,
                "The other leg must support the body through the swing");
    }

    @Test
    void walkingArticulatesTheLegAndKeepsItsSupportingFootClearOfTheGround() {
        float maximumFold = 0;
        for (int i = 0; i <= 400; i++) {
            Pose pose = sample(IDLE, 0, 0, 0, (i / 400F) / .22F, .2F, 0, 0, false);
            maximumFold = Math.max(maximumFold, pose.get(TARSUS_LEFT, PITCH));
            assertTrue(
                    footBottom(pose, HIP_LEFT) <= GROUND_Y + .0001,
                    "The bent leg must not clip through its ground contact");
            assertTrue(footBottom(pose, HIP_RIGHT) <= GROUND_Y + .0001);
        }
        assertTrue(maximumFold > 1.0, "Walking should clearly fold the hock, rather than swinging a rigid leg");
        Pose lifted = sample(IDLE, 0, 0, 0, .68F / .22F, .2F, 0, 0, false);
        assertTrue(lifted.get(SHIN_LEFT, PITCH) < -.35F);
    }

    @Test
    void headAdvancesTwicePerStrideWithACoordinatedLevelBillAndStopsWithTheBird() {
        Pose forward = sample(IDLE, 0, 0, 0, 0, .2F, 0, 0, false);
        Pose held = sample(IDLE, 0, 0, 0, .35F / .22F, .2F, 0, 0, false);
        assertTrue(forward.get(NECK_ROOT, PITCH) - held.get(NECK_ROOT, PITCH) > .30F);
        assertTrue(held.get(NECK_ROOT, Z) - forward.get(NECK_ROOT, Z) > .4F);
        for (float step : new float[] {0, .10F, .35F, .47F, .50F, .85F, .97F}) {
            Pose pose = sample(IDLE, 0, 0, 0, step / .22F, .2F, 0, 0, false);
            assertEquals(0, pose.get(NECK_ROOT, PITCH) + pose.get(NECK_KINK, PITCH) + pose.get(ATLAS, PITCH), .00001F);
        }
        assertEquals(
                forward.get(NECK_ROOT, PITCH),
                sample(IDLE, 0, 0, 0, .5F / .22F, .2F, 0, 0, false).get(NECK_ROOT, PITCH),
                .00001F);
        assertPoseEquals(sample(IDLE, 0, 0, 0, 0, 0, 0, 0, false), sample(IDLE, 0, 0, 0, 123, 0, 0, 0, false));
    }

    @Test
    void gesturesHaveDistinctReadablePosesAndRecoveryKeepsItsChosenType() {
        Pose stretch = actionPose(STRETCHING, 28, false);
        assertTrue(stretch.get(SHOULDER_LEFT, ROLL) < -1.0F && stretch.get(SHOULDER_RIGHT, ROLL) > 1.0F);
        Pose preen = actionPose(PREENING, 36, false);
        assertTrue(Math.abs(preen.get(NECK_ROOT, YAW)) > 2.0F && preen.get(ATLAS, PITCH) > .60F);
        for (int phase : new int[] {PREENING, STRIKING}) {
            float time = duration(phase) * .5F;
            assertPoseEquals(
                    sample(phase, time, 25, 0, 0, 0, -.65F, -.18F, true),
                    sample(phase, time, 25, 0, 0, 0, .65F, .22F, true));
        }
        Pose caught = actionPose(RECOVERING, 0, true), empty = actionPose(RECOVERING, 0, false);
        assertTrue(
                caught.get(NECK_ROOT, PITCH) - empty.get(NECK_ROOT, PITCH) > .4F,
                "A successful strike and an empty scan must recover from their own starting pose");
    }

    @Test
    void curiousWatchingAndBillWipingHaveDistinctMirroredMotionWithPlantedFeet() {
        Pose watch = sample(WATCHING, 20, 0, 0, 0, 0, 0, 0, false);
        Pose mirror = sample(WATCHING, 20, 0, 1, 0, 0, 0, 0, false);
        assertTrue(
                watch.get(ATLAS, YAW) > .5F && watch.get(ATLAS, ROLL) > .1F,
                "Watching must visibly turn and cock the head");
        assertEquals(-watch.get(ATLAS, YAW), mirror.get(ATLAS, YAW), .00001F, "Neighbours can watch to opposite sides");
        Pose wipeOut = actionPose(BILL_WIPING, BILL_WIPE_TICKS * .24F, false);
        Pose wipeBack = actionPose(BILL_WIPING, BILL_WIPE_TICKS * .36F, false);
        assertTrue(
                wipeOut.get(NECK_ROOT, YAW) - wipeBack.get(NECK_ROOT, YAW) > .25F,
                "Bill cleaning needs an obvious repeated sideways wipe");
        for (int phase : new int[] {WATCHING, BILL_WIPING})
            for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
                for (float tick = 0; tick <= duration(phase); tick += .5F) {
                    Pose pose = sample(phase, tick, 72, seed, 0, 0, 0, 0, false);
                    assertTrue(
                            footBottom(pose, HIP_LEFT) <= GROUND_Y + .0001,
                            "A cosmetic gesture must not push a foot through the riverbed");
                    assertTrue(footBottom(pose, HIP_RIGHT) <= GROUND_Y + .0001);
                    assertEquals(
                            GROUND_Y,
                            Math.max(footBottom(pose, HIP_LEFT), footBottom(pose, HIP_RIGHT)),
                            .0001,
                            "At least one foot must remain planted through the idle-to-gesture blend");
                }
            }
    }

    @Test
    void flightTransitionsMeetExactlyAndLandBackAtTheIdlePose() {
        for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
            float time = 97;
            assertPoseEquals(
                    sample(IDLE, 0, time, seed, 0, 0, .2F, -.1F, false),
                    sample(TAKEOFF, 0, time, seed, 0, 0, .2F, -.1F, false));
            assertPoseEquals(
                    sample(TAKEOFF, TAKEOFF_TICKS, time, seed, 0, 0, .2F, -.1F, false),
                    sample(FLYING, 0, time, seed, 0, 0, .2F, -.1F, false));
            assertPoseEquals(
                    sample(FLYING, 0, time, seed, 0, 0, .2F, -.1F, false),
                    sample(LANDING, 0, time, seed, 0, 0, .2F, -.1F, false));
            assertPoseEquals(
                    sample(LANDING, LANDING_TICKS, time, seed, 0, 0, .2F, -.1F, false),
                    sample(IDLE, 0, time, seed, 0, 0, .2F, -.1F, false));
        }
    }

    @Test
    void flightHasVisibleFlappingThenAStableGlideAndTrailingLegs() {
        Pose up = sample(FLYING, 40, 4.8F, 0, 0, 0, 0, 0, false);
        Pose down = sample(FLYING, 40, 11.52F, 0, 0, 0, 0, 0, false);
        assertTrue(
                Math.abs(up.get(SHOULDER_LEFT, ROLL) - down.get(SHOULDER_LEFT, ROLL)) > 1.2F,
                "A flight cycle needs a clearly visible wing stroke");
        Pose glideA = sample(FLYING, 40, 104, 0, 0, 0, 0, 0, false);
        Pose glideB = sample(FLYING, 40, 128, 0, 0, 0, 0, 0, false);
        assertEquals(glideA.get(SHOULDER_LEFT, ROLL), glideB.get(SHOULDER_LEFT, ROLL), .001F);
        assertEquals(-glideA.get(SHOULDER_LEFT, ROLL), glideA.get(SHOULDER_RIGHT, ROLL), .00001F);
        assertTrue(
                glideA.get(HIP_LEFT, PITCH) > 1.0F && glideA.get(HIP_RIGHT, PITCH) > 1.0F,
                "Airborne legs should trail behind the bird rather than continue their ground gait");
    }

    @Test
    void takeoffUsesRepeatedPowerStrokesEvenDuringTheCruiseGlideClock() {
        for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
            float previous = sample(TAKEOFF, 3, 107, seed, 0, 0, 0, 0, false).get(SHOULDER_LEFT, ROLL);
            double travel = 0;
            int downstrokePeaks = 0;
            float lastDelta = 0;
            for (float tick = 3.125F; tick <= 18; tick += .125F) {
                Pose pose = sample(TAKEOFF, tick, 104 + tick, seed, 0, 0, 0, 0, false);
                float roll = pose.get(SHOULDER_LEFT, ROLL), delta = roll - previous;
                travel += Math.abs(delta);
                if (lastDelta > .0001F && delta < -.0001F && previous > -.8F) downstrokePeaks++;
                previous = roll;
                lastDelta = delta;
                assertEquals(
                        -roll,
                        pose.get(SHOULDER_RIGHT, ROLL),
                        .02F,
                        "The two wings must deliver a coordinated power stroke");
            }
            assertTrue(
                    downstrokePeaks >= 3, "Takeoff needs three clear downstrokes rather than inheriting a slow glide");
            assertTrue(travel > 10, "The power strokes must have a visible full sweep");
        }
    }

    @Test
    void takeoffAnticipationKeepsTheFeetPlantedBeforeTuckingTheLegs() {
        Pose crouch = actionPose(TAKEOFF, 2, false);
        assertTrue(crouch.get(TRUNK, Y) > .85F, "The body should visibly compress before lifting");
        assertEquals(GROUND_Y, footBottom(crouch, HIP_LEFT), .00003);
        assertEquals(GROUND_Y, footBottom(crouch, HIP_RIGHT), .00003);
        Pose tucked = actionPose(TAKEOFF, 18, false);
        assertTrue(
                tucked.get(HIP_LEFT, PITCH) > 1.2F && tucked.get(HIP_RIGHT, PITCH) > 1.2F,
                "Legs trail behind only after the initial push-off");
    }

    @Test
    void sleepClosesBothEyesAndLeavesExactlyOneFootSupportingTheBird() {
        for (int seed : new int[] {0, 1}) {
            Pose pose = sample(SLEEPING, 200, 80, seed, 1, .2F, .65F, .22F, false);
            assertEquals(EYELID_CLOSED_SCALE, pose.get(EYELID_LEFT, SCALE_Y), .0001F);
            assertEquals(EYELID_CLOSED_SCALE, pose.get(EYELID_RIGHT, SCALE_Y), .0001F);
            int support = seed == 0 ? HIP_RIGHT : HIP_LEFT;
            int raised = seed == 0 ? HIP_LEFT : HIP_RIGHT;
            assertEquals(GROUND_Y, footBottom(pose, support), .00002);
            assertTrue(
                    footBottom(pose, raised) < GROUND_Y - 4.0,
                    "One resting foot must visibly lift while the other meets the ground");
        }
    }

    @Test
    void restingLegFoldsAtTheHockWithoutPassingThroughTheGround() {
        for (int phase : new int[] {RESTING, SLEEPING}) {
            for (int seed : new int[] {0, 1}) {
                for (float tick = 0; tick <= 20; tick += .125F) {
                    Pose pose = sample(phase, tick, 80, seed, 0, 0, 0, 0, false);
                    assertTrue(
                            footBottom(pose, HIP_LEFT) <= GROUND_Y + .0001,
                            "The folding foot must clear the ground throughout the transition");
                    assertTrue(footBottom(pose, HIP_RIGHT) <= GROUND_Y + .0001);
                }
                Pose settled = sample(phase, 20, 80, seed, 0, 0, 0, 0, false);
                int tarsus = seed == 0 ? TARSUS_LEFT : TARSUS_RIGHT;
                assertTrue(
                        settled.get(tarsus, PITCH) > 2.0F,
                        "The resting leg should visibly fold, rather than translate a straight leg");
            }
        }
    }

    @Test
    void nestingAndFeedingHaveReadableBeakMotionAndFinishWithoutSnapping() {
        for (int phase : new int[] {FEEDING, BUILDING}) {
            Pose neutral = sample(IDLE, 0, 72, 1, 0, 0, .2F, -.1F, false);
            assertPoseEquals(neutral, sample(phase, 0, 72, 1, 0, 0, .2F, -.1F, false));
            assertPoseEquals(neutral, sample(phase, duration(phase), 72, 1, 0, 0, .2F, -.1F, false));
            Pose working = actionPose(phase, duration(phase) * .5F, false);
            assertTrue(working.get(NECK_ROOT, PITCH) > .4F);
            assertTrue(working.get(BILL_LOWER, PITCH) > .06F);
            assertEquals(GROUND_Y, footBottom(working, HIP_LEFT), .00002);
            assertEquals(GROUND_Y, footBottom(working, HIP_RIGHT), .00002);
        }
    }

    @Test
    void longRunningRestAndWeatherPhasesStayFiniteAndStartFromIdle() {
        for (int phase : new int[] {RESTING, SLEEPING, SHELTERING}) {
            for (int seed : new int[] {0, 1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                assertPoseEquals(
                        sample(IDLE, 0, 72, seed, 0, 0, .2F, -.1F, false),
                        sample(phase, 0, 72, seed, 0, 0, .2F, -.1F, false));
                Pose held = sample(phase, 6000, 23999.75F, seed, 0, 0, .2F, -.1F, false);
                for (int part = 0; part < PART_COUNT; part++)
                    for (int channel = 0; channel < 9; channel++) {
                        assertTrue(Float.isFinite(held.get(part, channel)));
                    }
                assertTrue(footBottom(held, HIP_LEFT) <= GROUND_Y + .0001);
                assertTrue(footBottom(held, HIP_RIGHT) <= GROUND_Y + .0001);
            }
        }
    }

    @Test
    void glideWingSurfacesAreActuallyParallelToTheGroundAfterAllParentRotations() {
        Pose glide = sample(FLYING, 60, 104, 0, 0, 0, 0, 0, false);
        for (int shoulder : new int[] {SHOULDER_LEFT, SHOULDER_RIGHT}) {
            int shape = shoulder == SHOULDER_LEFT ? INNER_WING_LEFT : INNER_WING_RIGHT;
            double mirror = shoulder == SHOULDER_LEFT ? 1 : -1;
            double[] normal = rotate3(
                    new double[] {1, 0, 0},
                    WING_REST_PITCH + glide.get(shape, PITCH),
                    mirror * WING_REST_YAW + glide.get(shape, YAW),
                    mirror * WING_REST_ROLL + glide.get(shape, ROLL));
            normal = rotate3(normal, glide.get(shoulder, PITCH), glide.get(shoulder, YAW), glide.get(shoulder, ROLL));
            normal = rotate3(normal, glide.get(TRUNK, PITCH), glide.get(TRUNK, YAW), glide.get(TRUNK, ROLL));
            assertEquals(
                    1,
                    Math.abs(normal[1]),
                    .00001,
                    "The full wing plane must face up/down, rather than inheriting the torso's tilt");
            assertEquals(0, normal[0], .00001);
            assertEquals(0, normal[2], .00001);
        }
    }

    @Test
    void landingHasRepeatedRapidBrakingBeatsEvenWhenCruisingBirdsWouldGlide() {
        float previous = sample(LANDING, 2, 106, 0, 0, 0, 0, 0, false).get(SHOULDER_LEFT, ROLL);
        float lastDelta = 0;
        int peaks = 0;
        double travel = 0;
        for (float t = 2.125F; t <= 17; t += .125F) {
            float roll = sample(LANDING, t, 104 + t, 0, 0, 0, 0, 0, false).get(SHOULDER_LEFT, ROLL);
            float delta = roll - previous;
            travel += Math.abs(delta);
            if (lastDelta > .0001F && delta < -.0001F) peaks++;
            previous = roll;
            lastDelta = delta;
        }
        assertTrue(peaks >= 2, "Approaching the ground needs several braking strokes within one second");
        assertTrue(travel > 5, "Landing must have a visibly energetic wing sweep even during the cruise glide period");
    }

    @Test
    void landingReachesForTheGroundAndIsPlantedFromTouchdown() {
        Pose trailing = actionPose(LANDING, 0, false), reaching = actionPose(LANDING, 8, false);
        assertTrue(trailing.get(HIP_LEFT, PITCH) > 1.0F, "Landing starts from flight's trailing legs");
        assertTrue(
                reaching.get(HIP_LEFT, PITCH) < -.2F && reaching.get(HIP_RIGHT, PITCH) < -.2F,
                "Before touchdown the legs swing down and forward to meet the ground");
        assertTrue(
                reaching.get(TRUNK, PITCH) < 0,
                "The body flares up past its standing angle to brake, rather than staying level as in flight");
        assertTrue(
                reaching.get(NECK_ROOT, PITCH) > trailing.get(NECK_ROOT, PITCH) + 1.5F,
                "The neck stretches out of flight's S towards the landing spot");
        // HeronEntity's braking descent touches down about halfway through (tick 10), so from then on the feet
        // must stand on the ground: not hang in the air in a planted pose, nor sink into it.
        for (float t = 10; t <= LANDING_TICKS; t += .5F) {
            Pose pose = actionPose(LANDING, t, false);
            assertEquals(GROUND_Y, footBottom(pose, HIP_LEFT), .0001, "left foot at landing tick " + t);
            assertEquals(GROUND_Y, footBottom(pose, HIP_RIGHT), .0001, "right foot at landing tick " + t);
        }
        Pose touchdown = sample(LANDING, 10, 107, 0, 0, 0, 0, 0, false);
        assertTrue(
                touchdown.get(SHOULDER_LEFT, ROLL) < -1.9F && touchdown.get(SHOULDER_RIGHT, ROLL) > 1.9F,
                "The wings are held up at touchdown and only then fold");
    }

    @Test
    void takeoffStretchesTheNeckAndLetsTheLegsHangBeforeTheyTrail() {
        Pose standing = actionPose(TAKEOFF, 0, false),
                climbing = actionPose(TAKEOFF, 9, false),
                flying = actionPose(TAKEOFF, TAKEOFF_TICKS, false);
        assertTrue(
                climbing.get(NECK_ROOT, PITCH) > standing.get(NECK_ROOT, PITCH) + .5F,
                "The neck stretches forward as the bird leaves the ground");
        assertTrue(
                flying.get(NECK_ROOT, PITCH) < standing.get(NECK_ROOT, PITCH) - .5F,
                "It is folded back into flight's S by the end of take-off");
        float neckTilt = climbing.get(TRUNK, PITCH)
                + climbing.get(NECK_ROOT, PITCH)
                + climbing.get(NECK_KINK, PITCH)
                + climbing.get(ATLAS, PITCH);
        assertEquals(0, neckTilt, .05F, "The bill stays level while the body tilts ahead of the neck");
        assertTrue(
                climbing.get(HIP_LEFT, PITCH) > 0 && climbing.get(HIP_LEFT, PITCH) < .6F,
                "Just off the ground the legs hang below the bird, not yet trailing");
        assertTrue(
                climbing.get(TRUNK, PITCH) > .15F && climbing.get(TRUNK, PITCH) < .55F,
                "The climbing body is tilted part way between standing and level flight");
    }

    @Test
    void airborneToesCloseAlongTheShanksInsteadOfStandingOut() {
        Pose glide = sample(FLYING, 60, 104, 0, 0, 0, 0, 0, false);
        for (int foot : new int[] {TOES_LEFT, TOES_RIGHT})
            assertTrue(glide.get(foot, PITCH) < -1.0F, "Front toes point back along the trailing shank");
        for (int toe : new int[] {HIND_TOE_LEFT, HIND_TOE_RIGHT})
            assertTrue(glide.get(toe, PITCH) > 1.0F, "The hind toe closes up along the shank too");
    }

    private static double[] rotate3(double[] v, double pitch, double yaw, double roll) {
        double x = v[0],
                y = v[1] * Math.cos(pitch) - v[2] * Math.sin(pitch),
                z = v[1] * Math.sin(pitch) + v[2] * Math.cos(pitch);
        double nx = x * Math.cos(yaw) + z * Math.sin(yaw);
        z = -x * Math.sin(yaw) + z * Math.cos(yaw);
        x = nx;
        return new double[] {x * Math.cos(roll) - y * Math.sin(roll), x * Math.sin(roll) + y * Math.cos(roll), z};
    }

    private static double footBottom(Pose pose, int hip) {
        // Independent forward kinematics from the hip joint through the shin, tarsus, toes and
        // hind toe, rather than a single straight-leg formula.
        boolean left = hip == HIP_LEFT;
        double lowest = -Double.MAX_VALUE;
        for (int digit = 0; digit < 2; digit++) {
            boolean front = digit == 0;
            double[] toe = front ? FRONT_TOE : HIND_TOE;
            int toePart = front ? (left ? TOES_LEFT : TOES_RIGHT) : (left ? HIND_TOE_LEFT : HIND_TOE_RIGHT);
            double toePitch = (front ? TOES_REST : HIND_TOE_REST) + pose.get(toePart, PITCH);
            for (int iy = 0; iy < 2; iy++)
                for (int iz = 0; iz < 2; iz++) {
                    double[] point = rotate(toe[0] + iy * toe[1], toe[2] + iz * toe[3], toePitch);
                    point[0] += TARSUS_TO_TOES;
                    point[1] += front ? 0 : HIND_TOE_BACK;
                    point = rotate(
                            point[0], point[1], TARSUS_REST + pose.get(left ? TARSUS_LEFT : TARSUS_RIGHT, PITCH));
                    point[0] += SHIN_TO_HOCK;
                    point = rotate(point[0], point[1], SHIN_REST + pose.get(left ? SHIN_LEFT : SHIN_RIGHT, PITCH));
                    point = rotate(point[0], point[1], pose.get(hip, PITCH));
                    lowest = Math.max(lowest, point[0]);
                }
        }
        return ADULT_OFFSET_Y + ADULT_SCALE * (HIP_Y + pose.get(hip, Y) + lowest);
    }

    private static double[] rotate(double y, double z, double angle) {
        return new double[] {y * Math.cos(angle) - z * Math.sin(angle), y * Math.sin(angle) + z * Math.cos(angle)};
    }
}
