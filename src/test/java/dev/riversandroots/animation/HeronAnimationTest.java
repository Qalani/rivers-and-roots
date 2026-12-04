package dev.riversandroots.animation;

import static dev.riversandroots.animation.HeronAnimation.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Regression checks for motion continuity and the foot contacts visible to players. */
final class HeronAnimationTest {
    // The generated adult transform (scale .8) places a planted foot exactly on the ground.
    private static final double GROUND_Y = 24.0;
    // Leg geometry from art/heron.bbmodel, repeated here so the kinematics stay independent.
    private static final double ADULT_OFFSET_Y = 4.5575424, HIP_Y = 7, THIGH_LENGTH = 7, ANKLE_LENGTH = 9;
    private static final double THIGH_REST = .1570796,
            ANKLE_REST = -.296706,
            TOE_REST = .1745329,
            HIND_TOE_REST = -.0298132;
    private static final double HIND_TOE_Z = .5, TOE_MIN_Z = -3, HIND_TOE_MIN_Z = .5;
    // Folded wing rest rotation and the eyelid scale that covers the eye, from the same design.
    private static final double WING_REST_PITCH = .9075712, WING_REST_ROLL = .0349066;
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
        float minHeadYaw = a.get(HEAD, YAW), maxHeadYaw = minHeadYaw;
        for (int time = 1; time <= 160; time++) {
            Pose b = sample(IDLE, 0, time, Integer.MAX_VALUE, 0, 0, 0, 0, false);
            minHeadYaw = Math.min(minHeadYaw, b.get(HEAD, YAW));
            maxHeadYaw = Math.max(maxHeadYaw, b.get(HEAD, YAW));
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
                minHead = Math.min(minHead, pose.get(HEAD, YAW));
                maxHead = Math.max(maxHead, pose.get(HEAD, YAW));
                minBody = Math.min(minBody, pose.get(BODY, Y));
                maxBody = Math.max(maxBody, pose.get(BODY, Y));
                assertEquals(
                        GROUND_Y,
                        footBottom(pose, LEFT_LEG),
                        .0001,
                        "A quiet shelter shift keeps the left foot planted");
                assertEquals(
                        GROUND_Y,
                        footBottom(pose, RIGHT_LEG),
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
            largestLidScale = Math.max(largestLidScale, pose.get(LEFT_EYELID, SCALE_Y));
            assertEquals(pose.get(LEFT_EYELID, SCALE_Y), pose.get(RIGHT_EYELID, SCALE_Y));
            assertTrue(pose.get(LEFT_EYELID, SCALE_Y) >= 1
                    && pose.get(LEFT_EYELID, SCALE_Y) <= EYELID_CLOSED_SCALE + .0001);
            assertTrue(footBottom(pose, LEFT_LEG) <= GROUND_Y + .0001);
            assertTrue(footBottom(pose, RIGHT_LEG) <= GROUND_Y + .0001);
        }
        assertTrue(largestLidScale > 12, "The blink must cover the eye at its peak");
        for (float boundary : new float[] {32.0F, 37.6F, 107.2F, 112.8F, 46.4F, 68.8F, 121.6F, 144.0F}) {
            Pose before = sample(IDLE, 0, boundary - .001F, 0, 0, 0, 0, 0, false);
            Pose after = sample(IDLE, 0, boundary + .001F, 0, 0, 0, 0, 0, false);
            assertEquals(
                    before.get(LEFT_EYELID, SCALE_Y),
                    after.get(LEFT_EYELID, SCALE_Y),
                    .001F,
                    "Opening and closing the eyelid should enter and leave continuously");
            assertEquals(
                    footBottom(before, LEFT_LEG),
                    footBottom(after, LEFT_LEG),
                    .001,
                    "A resting foot should lift and settle without a height jump");
            assertEquals(footBottom(before, RIGHT_LEG), footBottom(after, RIGHT_LEG), .001);
        }
    }

    @Test
    void walkingHasPlantedStanceAndAVisibleSwingFoot() {
        for (float phase : new float[] {0, .25F, .50F}) {
            Pose pose = sample(IDLE, 0, 0, 0, phase / .22F, .2F, 0, 0, false);
            assertEquals(
                    GROUND_Y,
                    footBottom(pose, LEFT_LEG),
                    .00002,
                    "The stance foot must meet the ground rather than sink or float");
        }
        Pose swing = sample(IDLE, 0, 0, 0, .8F / .22F, .2F, 0, 0, false);
        assertTrue(footBottom(swing, LEFT_LEG) < GROUND_Y - 1.7, "Swing foot needs a clear lift");
        assertEquals(
                GROUND_Y,
                footBottom(swing, RIGHT_LEG),
                .00002,
                "The other leg must support the body through the swing");
    }

    @Test
    void walkingArticulatesTheLegAndKeepsItsSupportingFootClearOfTheGround() {
        float maximumFold = 0;
        for (int i = 0; i <= 400; i++) {
            Pose pose = sample(IDLE, 0, 0, 0, (i / 400F) / .22F, .2F, 0, 0, false);
            maximumFold = Math.max(maximumFold, pose.get(MESH_LEFT_ANKLE, PITCH));
            assertTrue(
                    footBottom(pose, LEFT_LEG) <= GROUND_Y + .0001,
                    "The bent leg must not clip through its ground contact");
            assertTrue(footBottom(pose, RIGHT_LEG) <= GROUND_Y + .0001);
        }
        assertTrue(maximumFold > 1.0, "Walking should clearly fold the hock, rather than swinging a rigid leg");
        Pose lifted = sample(IDLE, 0, 0, 0, .68F / .22F, .2F, 0, 0, false);
        assertTrue(lifted.get(MESH_LEFT_THIGH, PITCH) < -.35F);
    }

    @Test
    void headAdvancesTwicePerStrideWithACoordinatedLevelBillAndStopsWithTheBird() {
        Pose forward = sample(IDLE, 0, 0, 0, 0, .2F, 0, 0, false);
        Pose held = sample(IDLE, 0, 0, 0, .35F / .22F, .2F, 0, 0, false);
        assertTrue(forward.get(LOWER_NECK, PITCH) - held.get(LOWER_NECK, PITCH) > .30F);
        assertTrue(held.get(LOWER_NECK, Z) - forward.get(LOWER_NECK, Z) > .4F);
        for (float step : new float[] {0, .10F, .35F, .47F, .50F, .85F, .97F}) {
            Pose pose = sample(IDLE, 0, 0, 0, step / .22F, .2F, 0, 0, false);
            assertEquals(0, pose.get(LOWER_NECK, PITCH) + pose.get(UPPER_NECK, PITCH) + pose.get(HEAD, PITCH), .00001F);
        }
        assertEquals(
                forward.get(LOWER_NECK, PITCH),
                sample(IDLE, 0, 0, 0, .5F / .22F, .2F, 0, 0, false).get(LOWER_NECK, PITCH),
                .00001F);
        assertPoseEquals(sample(IDLE, 0, 0, 0, 0, 0, 0, 0, false), sample(IDLE, 0, 0, 0, 123, 0, 0, 0, false));
    }

    @Test
    void gesturesHaveDistinctReadablePosesAndRecoveryKeepsItsChosenType() {
        Pose stretch = actionPose(STRETCHING, 28, false);
        assertTrue(stretch.get(LEFT_WING, ROLL) < -1.0F && stretch.get(RIGHT_WING, ROLL) > 1.0F);
        Pose preen = actionPose(PREENING, 36, false);
        assertTrue(Math.abs(preen.get(LOWER_NECK, YAW)) > 2.0F && preen.get(HEAD, PITCH) > .60F);
        for (int phase : new int[] {PREENING, STRIKING}) {
            float time = duration(phase) * .5F;
            assertPoseEquals(
                    sample(phase, time, 25, 0, 0, 0, -.65F, -.18F, true),
                    sample(phase, time, 25, 0, 0, 0, .65F, .22F, true));
        }
        Pose caught = actionPose(RECOVERING, 0, true), empty = actionPose(RECOVERING, 0, false);
        assertTrue(
                caught.get(LOWER_NECK, PITCH) - empty.get(LOWER_NECK, PITCH) > .4F,
                "A successful strike and an empty scan must recover from their own starting pose");
    }

    @Test
    void curiousWatchingAndBillWipingHaveDistinctMirroredMotionWithPlantedFeet() {
        Pose watch = sample(WATCHING, 20, 0, 0, 0, 0, 0, 0, false);
        Pose mirror = sample(WATCHING, 20, 0, 1, 0, 0, 0, 0, false);
        assertTrue(
                watch.get(HEAD, YAW) > .5F && watch.get(HEAD, ROLL) > .1F,
                "Watching must visibly turn and cock the head");
        assertEquals(-watch.get(HEAD, YAW), mirror.get(HEAD, YAW), .00001F, "Neighbours can watch to opposite sides");
        Pose wipeOut = actionPose(BILL_WIPING, BILL_WIPE_TICKS * .24F, false);
        Pose wipeBack = actionPose(BILL_WIPING, BILL_WIPE_TICKS * .36F, false);
        assertTrue(
                wipeOut.get(LOWER_NECK, YAW) - wipeBack.get(LOWER_NECK, YAW) > .25F,
                "Bill cleaning needs an obvious repeated sideways wipe");
        for (int phase : new int[] {WATCHING, BILL_WIPING})
            for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
                for (float tick = 0; tick <= duration(phase); tick += .5F) {
                    Pose pose = sample(phase, tick, 72, seed, 0, 0, 0, 0, false);
                    assertTrue(
                            footBottom(pose, LEFT_LEG) <= GROUND_Y + .0001,
                            "A cosmetic gesture must not push a foot through the riverbed");
                    assertTrue(footBottom(pose, RIGHT_LEG) <= GROUND_Y + .0001);
                    assertEquals(
                            GROUND_Y,
                            Math.max(footBottom(pose, LEFT_LEG), footBottom(pose, RIGHT_LEG)),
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
                Math.abs(up.get(LEFT_WING, ROLL) - down.get(LEFT_WING, ROLL)) > 1.2F,
                "A flight cycle needs a clearly visible wing stroke");
        Pose glideA = sample(FLYING, 40, 104, 0, 0, 0, 0, 0, false);
        Pose glideB = sample(FLYING, 40, 128, 0, 0, 0, 0, 0, false);
        assertEquals(glideA.get(LEFT_WING, ROLL), glideB.get(LEFT_WING, ROLL), .001F);
        assertEquals(-glideA.get(LEFT_WING, ROLL), glideA.get(RIGHT_WING, ROLL), .00001F);
        assertTrue(
                glideA.get(LEFT_LEG, PITCH) > 1.0F && glideA.get(RIGHT_LEG, PITCH) > 1.0F,
                "Airborne legs should trail behind the bird rather than continue their ground gait");
    }

    @Test
    void takeoffUsesRepeatedPowerStrokesEvenDuringTheCruiseGlideClock() {
        for (int seed : new int[] {0, 1, Integer.MAX_VALUE}) {
            float previous = sample(TAKEOFF, 3, 107, seed, 0, 0, 0, 0, false).get(LEFT_WING, ROLL);
            double travel = 0;
            int downstrokePeaks = 0;
            float lastDelta = 0;
            for (float tick = 3.125F; tick <= 18; tick += .125F) {
                Pose pose = sample(TAKEOFF, tick, 104 + tick, seed, 0, 0, 0, 0, false);
                float roll = pose.get(LEFT_WING, ROLL), delta = roll - previous;
                travel += Math.abs(delta);
                if (lastDelta > .0001F && delta < -.0001F && previous > -.8F) downstrokePeaks++;
                previous = roll;
                lastDelta = delta;
                assertEquals(
                        -roll,
                        pose.get(RIGHT_WING, ROLL),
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
        assertTrue(crouch.get(BODY, Y) > .85F, "The body should visibly compress before lifting");
        assertEquals(GROUND_Y, footBottom(crouch, LEFT_LEG), .00003);
        assertEquals(GROUND_Y, footBottom(crouch, RIGHT_LEG), .00003);
        Pose tucked = actionPose(TAKEOFF, 18, false);
        assertTrue(
                tucked.get(LEFT_LEG, PITCH) > 1.4F && tucked.get(RIGHT_LEG, PITCH) > 1.4F,
                "Legs trail behind only after the initial push-off");
    }

    @Test
    void sleepClosesBothEyesAndLeavesExactlyOneFootSupportingTheBird() {
        for (int seed : new int[] {0, 1}) {
            Pose pose = sample(SLEEPING, 200, 80, seed, 1, .2F, .65F, .22F, false);
            assertEquals(EYELID_CLOSED_SCALE, pose.get(LEFT_EYELID, SCALE_Y), .0001F);
            assertEquals(EYELID_CLOSED_SCALE, pose.get(RIGHT_EYELID, SCALE_Y), .0001F);
            int support = seed == 0 ? RIGHT_LEG : LEFT_LEG;
            int raised = seed == 0 ? LEFT_LEG : RIGHT_LEG;
            assertEquals(GROUND_Y, footBottom(pose, support), .00002);
            assertTrue(
                    footBottom(pose, raised) < GROUND_Y - 4.0,
                    "One resting foot must visibly lift while the other meets the ground");
        }
    }

    @Test
    void restingLegFoldsAtItsAnkleWithoutPassingThroughTheGround() {
        for (int phase : new int[] {RESTING, SLEEPING}) {
            for (int seed : new int[] {0, 1}) {
                for (float tick = 0; tick <= 20; tick += .125F) {
                    Pose pose = sample(phase, tick, 80, seed, 0, 0, 0, 0, false);
                    assertTrue(
                            footBottom(pose, LEFT_LEG) <= GROUND_Y + .0001,
                            "The folding foot must clear the ground throughout the transition");
                    assertTrue(footBottom(pose, RIGHT_LEG) <= GROUND_Y + .0001);
                }
                Pose settled = sample(phase, 20, 80, seed, 0, 0, 0, 0, false);
                int ankle = seed == 0 ? MESH_LEFT_ANKLE : MESH_RIGHT_ANKLE;
                assertTrue(
                        settled.get(ankle, PITCH) > 2.0F,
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
            assertTrue(working.get(LOWER_NECK, PITCH) > .4F);
            assertTrue(working.get(MESH_LOWER_BEAK, PITCH) > .06F);
            assertEquals(GROUND_Y, footBottom(working, LEFT_LEG), .00002);
            assertEquals(GROUND_Y, footBottom(working, RIGHT_LEG), .00002);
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
                assertTrue(footBottom(held, LEFT_LEG) <= GROUND_Y + .0001);
                assertTrue(footBottom(held, RIGHT_LEG) <= GROUND_Y + .0001);
            }
        }
    }

    @Test
    void glideWingSurfacesAreActuallyParallelToTheGroundAfterAllParentRotations() {
        Pose glide = sample(FLYING, 60, 104, 0, 0, 0, 0, 0, false);
        for (int wing : new int[] {LEFT_WING, RIGHT_WING}) {
            int mesh = wing == LEFT_WING ? MESH_LEFT_WING : MESH_RIGHT_WING;
            double restRoll = wing == LEFT_WING ? WING_REST_ROLL : -WING_REST_ROLL;
            double[] normal = rotate3(
                    new double[] {1, 0, 0},
                    WING_REST_PITCH + glide.get(mesh, PITCH),
                    glide.get(mesh, YAW),
                    restRoll + glide.get(mesh, ROLL));
            normal = rotate3(normal, glide.get(wing, PITCH), glide.get(wing, YAW), glide.get(wing, ROLL));
            normal = rotate3(normal, glide.get(BODY, PITCH), glide.get(BODY, YAW), glide.get(BODY, ROLL));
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
        float previous = sample(LANDING, 2, 106, 0, 0, 0, 0, 0, false).get(LEFT_WING, ROLL);
        float lastDelta = 0;
        int peaks = 0;
        double travel = 0;
        for (float t = 2.125F; t <= 17; t += .125F) {
            float roll = sample(LANDING, t, 104 + t, 0, 0, 0, 0, 0, false).get(LEFT_WING, ROLL);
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
        assertTrue(trailing.get(LEFT_LEG, PITCH) > 1.0F, "Landing starts from flight's trailing legs");
        assertTrue(
                reaching.get(LEFT_LEG, PITCH) < -.2F && reaching.get(RIGHT_LEG, PITCH) < -.2F,
                "Before touchdown the legs swing down and forward to meet the ground");
        assertTrue(
                reaching.get(BODY, PITCH) < 0,
                "The body flares up past its standing angle to brake, rather than staying level as in flight");
        assertTrue(
                reaching.get(LOWER_NECK, PITCH) > trailing.get(LOWER_NECK, PITCH) + 1.5F,
                "The neck stretches out of flight's S towards the landing spot");
        // HeronEntity's braking descent touches down about halfway through (tick 10), so from then on the feet
        // must stand on the ground: not hang in the air in a planted pose, nor sink into it.
        for (float t = 10; t <= LANDING_TICKS; t += .5F) {
            Pose pose = actionPose(LANDING, t, false);
            assertEquals(GROUND_Y, footBottom(pose, LEFT_LEG), .0001, "left foot at landing tick " + t);
            assertEquals(GROUND_Y, footBottom(pose, RIGHT_LEG), .0001, "right foot at landing tick " + t);
        }
        Pose touchdown = sample(LANDING, 10, 107, 0, 0, 0, 0, 0, false);
        assertTrue(
                touchdown.get(LEFT_WING, ROLL) < -1.9F && touchdown.get(RIGHT_WING, ROLL) > 1.9F,
                "The wings are held up at touchdown and only then fold");
    }

    @Test
    void takeoffStretchesTheNeckAndLetsTheLegsHangBeforeTheyTrail() {
        Pose standing = actionPose(TAKEOFF, 0, false),
                climbing = actionPose(TAKEOFF, 9, false),
                flying = actionPose(TAKEOFF, TAKEOFF_TICKS, false);
        assertTrue(
                climbing.get(LOWER_NECK, PITCH) > standing.get(LOWER_NECK, PITCH) + .5F,
                "The neck stretches forward as the bird leaves the ground");
        assertTrue(
                flying.get(LOWER_NECK, PITCH) < standing.get(LOWER_NECK, PITCH) - .5F,
                "It is folded back into flight's S by the end of take-off");
        float neckTilt = climbing.get(BODY, PITCH)
                + climbing.get(LOWER_NECK, PITCH)
                + climbing.get(UPPER_NECK, PITCH)
                + climbing.get(HEAD, PITCH);
        assertEquals(0, neckTilt, .05F, "The bill stays level while the body tilts ahead of the neck");
        assertTrue(
                climbing.get(LEFT_LEG, PITCH) > 0 && climbing.get(LEFT_LEG, PITCH) < .6F,
                "Just off the ground the legs hang below the bird, not yet trailing");
        assertTrue(
                climbing.get(BODY, PITCH) > .15F && climbing.get(BODY, PITCH) < .55F,
                "The climbing body is tilted part way between standing and level flight");
    }

    @Test
    void airborneToesCloseAlongTheShanksInsteadOfStandingOut() {
        Pose glide = sample(FLYING, 60, 104, 0, 0, 0, 0, 0, false);
        for (int foot : new int[] {MESH_LEFT_FOOT, MESH_RIGHT_FOOT})
            assertTrue(glide.get(foot, PITCH) < -1.0F, "Front toes point back along the trailing shank");
        for (int toe : new int[] {MESH_LEFT_TALON, MESH_RIGHT_TALON})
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

    private static double footBottom(Pose pose, int leg) {
        // Independent forward kinematics through the thigh, ankle, foot and
        // hind toe, rather than a single straight-leg formula.
        double lowest = -Double.MAX_VALUE;
        for (int part = 0; part < 2; part++) {
            int toePart = part == 0
                    ? (leg == LEFT_LEG ? MESH_LEFT_FOOT : MESH_RIGHT_FOOT)
                    : (leg == LEFT_LEG ? MESH_LEFT_TALON : MESH_RIGHT_TALON);
            double toePitch = (part == 0 ? TOE_REST : HIND_TOE_REST) + pose.get(toePart, PITCH);
            double toeZ = part == 0 ? 0 : HIND_TOE_Z;
            double minZ = part == 0 ? TOE_MIN_Z : HIND_TOE_MIN_Z;
            double sizeZ = part == 0 ? 4 : 2;
            for (int iy = 0; iy < 2; iy++)
                for (int iz = 0; iz < 2; iz++) {
                    double[] point = rotate(iy, minZ + iz * sizeZ, toePitch);
                    point[0] += ANKLE_LENGTH;
                    point[1] += toeZ;
                    point = rotate(
                            point[0],
                            point[1],
                            ANKLE_REST + pose.get(leg == LEFT_LEG ? MESH_LEFT_ANKLE : MESH_RIGHT_ANKLE, PITCH));
                    point[0] += THIGH_LENGTH;
                    point = rotate(
                            point[0],
                            point[1],
                            THIGH_REST + pose.get(leg == LEFT_LEG ? MESH_LEFT_THIGH : MESH_RIGHT_THIGH, PITCH));
                    point = rotate(point[0], point[1], pose.get(leg, PITCH));
                    lowest = Math.max(lowest, point[0]);
                }
        }
        return ADULT_OFFSET_Y + .8 * (HIP_Y + pose.get(leg, Y) + lowest);
    }

    private static double[] rotate(double y, double z, double angle) {
        return new double[] {y * Math.cos(angle) - z * Math.sin(angle), y * Math.sin(angle) + z * Math.cos(angle)};
    }
}
