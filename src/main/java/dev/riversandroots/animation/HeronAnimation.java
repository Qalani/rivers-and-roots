package dev.riversandroots.animation;

import java.util.Arrays;

/**
 * Pure pose calculator shared with the editable Blockbench animations and previews.
 * Generated from the declarative curves in art/generate_heron.py. Values are deltas
 * from the model's rest transforms, except scale channels, which start at one.
 */
public final class HeronAnimation {
    public static final int IDLE = 0;
    public static final int SCANNING = 1;
    public static final int STRIKING = 2;
    public static final int RECOVERING = 3;
    public static final int PREENING = 4;
    public static final int STRETCHING = 5;
    public static final int SHAKING = 6;
    public static final int TAKEOFF = 7;
    public static final int FLYING = 8;
    public static final int LANDING = 9;
    public static final int RESTING = 10;
    public static final int SLEEPING = 11;
    public static final int SHELTERING = 12;
    public static final int FEEDING = 13;
    public static final int BUILDING = 14;
    public static final int WATCHING = 15;
    public static final int BILL_WIPING = 16;
    public static final int SCAN_TICKS = 56;
    public static final int STRIKE_TICKS = 14;
    public static final int RECOVERY_TICKS = 24;
    public static final int PREEN_TICKS = 64;
    public static final int STRETCH_TICKS = 56;
    public static final int SHAKE_TICKS = 24;
    public static final int TAKEOFF_TICKS = 20;
    public static final int FLIGHT_CYCLE_TICKS = 24;
    public static final int LANDING_TICKS = 20;
    public static final int REST_CYCLE_TICKS = 160;
    public static final int FEED_TICKS = 40;
    public static final int BUILD_TICKS = 60;
    public static final int WATCH_TICKS = 60;
    public static final int BILL_WIPE_TICKS = 44;
    public static final int STANCE = 0;
    public static final int TRUNK = 1;
    public static final int RUMP = 2;
    public static final int SHOULDER_LEFT = 3;
    public static final int SHOULDER_RIGHT = 4;
    public static final int NECK_ROOT = 5;
    public static final int NECK_KINK = 6;
    public static final int ATLAS = 7;
    public static final int HIP_LEFT = 8;
    public static final int HIP_RIGHT = 9;
    public static final int TAIL_FAN_LEFT = 10;
    public static final int TAIL_FAN_RIGHT = 11;
    public static final int INNER_WING_LEFT = 12;
    public static final int OUTER_WING_LEFT = 13;
    public static final int INNER_WING_RIGHT = 14;
    public static final int OUTER_WING_RIGHT = 15;
    public static final int CRANIUM = 16;
    public static final int CREST = 17;
    public static final int BILL_UPPER = 18;
    public static final int BILL_LOWER = 19;
    public static final int NECK_CROOK = 20;
    public static final int NECK_STEM = 21;
    public static final int UNDERBODY = 22;
    public static final int DORSUM = 23;
    public static final int KEEL = 24;
    public static final int BREAST_PLUMES = 25;
    public static final int SHIN_LEFT = 26;
    public static final int TARSUS_LEFT = 27;
    public static final int TOES_LEFT = 28;
    public static final int HIND_TOE_LEFT = 29;
    public static final int SHIN_RIGHT = 30;
    public static final int TARSUS_RIGHT = 31;
    public static final int TOES_RIGHT = 32;
    public static final int HIND_TOE_RIGHT = 33;
    public static final int EYELID_LEFT = 34;
    public static final int EYELID_RIGHT = 35;
    public static final int PART_COUNT = 36;
    public static final int PITCH = 0, YAW = 1, ROLL = 2, X = 3, Y = 4, Z = 5, SCALE_X = 6, SCALE_Y = 7, SCALE_Z = 8;

    private static final float FOOT_REST_Y = 16.0957469F;
    private static final float[][] FOOT_CONTACT_POINTS = {
        {14.8388849F, -1.12169F},
        {14.8737913F, -5.1215377F},
        {15.0783318F, 0.8352435F},
        {15.095785F, -1.1646803F},
        {15.8388469F, -1.1129634F},
        {15.8737532F, -5.1128111F},
        {16.0782938F, 0.8439701F},
        {16.0957469F, -1.1559537F}
    };
    private static final float HAND_FOLD_RATE = 0.15F;
    private static final float HAND_FLICK_RATE = 0.25F;
    private static final float HAND_STILL_RATE = 0.06F;
    private static final float HAND_GLIDE_BOW = 0.16F;
    private static final float HAND_FOLD_DROOP = 0.45F;
    private static final float HAND_FLICK_LIFT = 0.22F;
    private static final float HAND_FOLD_SWEEP = 0.55F;
    private static final float TAIL_FLIGHT_FOLD = -0.3926991F;
    private static final float REACH_NECK_ROOT = 0.9F;
    private static final float REACH_NECK_KINK = -0.6F;
    private static final float REACH_ATLAS = -0.3F;
    private static final float REACH_TRUNK = -0.15F;
    private static final float REACH_RUMP = 0.2F;
    private static final float REACH_LEG = -0.45F;
    private static final float REACH_DANGLE = 0.3F;
    private static final float FLIGHT_TRUNK_PITCH = 0.7F;
    private static final float TOE_TRAIL_FRONT = -1.3F;
    private static final float TOE_TRAIL_HIND = 1.4F;
    private static final float REST_TOE_CURL_FRONT = 1.0F;
    private static final float REST_TOE_CURL_HIND = -0.5F;
    private static final float SLEEP_NECK_ROOT_PITCH = -1.28F;
    private static final float SLEEP_NECK_ROOT_YAW = 1.06F;
    private static final float SLEEP_NECK_KINK_PITCH = -1.51F;
    private static final float SLEEP_NECK_KINK_YAW = -0.15F;
    private static final float SLEEP_ATLAS_PITCH = -0.75F;
    private static final float SLEEP_ATLAS_YAW = 1.05F;
    private static final float SLEEP_ATLAS_ROLL = 0.21F;
    private static final float SLEEP_WING_ROLL = -0.35F;
    private static final float SLEEP_WING_OUT = 1.5F;
    private static final float SHIN_REST_PITCH = 0.1658063F;
    private static final float TARSUS_REST_PITCH = -0.5061455F;
    private static final float TOES_REST_PITCH = 0.3490659F;
    private static final float HIND_TOE_REST_PITCH = 0.3490659F;
    private static final float HOCK_Y = 6.38F;
    private static final float TOE_JOINT_Y = 9.5F;
    private static final float HIND_TOE_JOINT_Z = 0.75F;
    private static final float WING_REST_PITCH = 0.8031726F;
    private static final float WING_REST_YAW = 0.0671055F;
    private static final float WING_REST_ROLL = -0.0312879F;
    private static final float[][] FOOT_LOCAL_POINTS = {
        {0.0F, -0.4F, -3.0F},
        {0.0F, -0.4F, 1.0F},
        {0.0F, 0.6F, -3.0F},
        {0.0F, 0.6F, 1.0F},
        {1.0F, -0.4F, 0.25F},
        {1.0F, -0.4F, 2.25F},
        {1.0F, 0.6F, 0.25F},
        {1.0F, 0.6F, 2.25F}
    };
    private static final float[][] IDLE_POSE = {
        {1.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.25F, -0.17F, 0.5F, 0.0F, 0.75F, -0.17F, 1.0F, 0.0F},
        {1.0F, 3.0F, 0.0F, 0.0F, 0.0F, 0.2F, 0.22F, 0.48F, 0.0F, 0.73F, -0.22F, 1.0F, 0.0F},
        {1.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.2F, -0.018F, 0.48F, 0.0F, 0.73F, 0.018F, 1.0F, 0.0F},
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.21F, -0.055F, 0.45F, 0.035F, 0.7F, -0.045F, 1.0F, 0.0F},
        {5.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.09F, 0.36F, 0.09F, 0.58F, -0.1F, 0.78F, -0.1F, 1.0F, 0.0F},
        {7.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.22F, 0.36F, 0.22F, 0.58F, -0.24F, 0.78F, -0.24F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.18F, -0.06F, 0.36F, 0.045F, 0.58F, -0.04F, 0.78F, 0.065F, 1.0F, 0.0F},
        {7.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.23F, 0.045F, 0.4F, 0.0F, 0.65F, -0.04F, 0.83F, 0.0F, 1.0F, 0.0F},
        {3.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.25F, -0.022F, 0.5F, 0.0F, 0.75F, -0.022F, 1.0F, 0.0F},
        {4.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.25F, 0.022F, 0.5F, 0.0F, 0.75F, 0.022F, 1.0F, 0.0F},
        {2.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.25F, -0.025F, 0.5F, 0.0F, 0.75F, -0.025F, 1.0F, 0.0F},
        {8.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.29F, 0.0F, 0.33F, -0.1F, 0.38F, -0.1F, 0.43F, 0.0F, 1.0F, 0.0F},
        {8.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.29F, 0.0F, 0.33F, -0.75F, 0.38F, -0.75F, 0.43F, 0.0F, 1.0F, 0.0F},
        {9.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.76F, 0.0F, 0.8F, -0.1F, 0.85F, -0.1F, 0.9F, 0.0F, 1.0F, 0.0F},
        {9.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.76F, 0.0F, 0.8F, -0.75F, 0.85F, -0.75F, 0.9F, 0.0F, 1.0F, 0.0F}
    };
    private static final float[][] GAIT_BODY = {
        {1.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.25F, -0.16F, 0.5F, 0.0F, 0.75F, -0.16F, 1.0F, 0.0F},
        {1.0F, 3.0F, 0.0F, 0.0F, 0.0F, 0.25F, -0.18F, 0.5F, 0.0F, 0.75F, 0.18F, 1.0F, 0.0F},
        {1.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.25F, 0.025F, 0.5F, 0.0F, 0.75F, -0.025F, 1.0F, 0.0F},
        {
            5.0F, 0.0F, 0.0F, 0.0F, 0.2F, 0.1F, 0.14F, 0.32F, -0.13F, 0.36F, -0.13F, 0.47F, 0.2F, 0.5F, 0.2F, 0.6F,
            0.14F, 0.82F, -0.13F, 0.86F, -0.13F, 0.97F, 0.2F, 1.0F, 0.2F
        },
        {
            6.0F, 0.0F, 0.0F, 0.0F, -0.13F, 0.1F, -0.091F, 0.32F, 0.0845F, 0.36F, 0.0845F, 0.47F, -0.13F, 0.5F, -0.13F,
            0.6F, -0.091F, 0.82F, 0.0845F, 0.86F, 0.0845F, 0.97F, -0.13F, 1.0F, -0.13F
        },
        {
            7.0F, 0.0F, 0.0F, 0.0F, -0.07F, 0.1F, -0.049F, 0.32F, 0.0455F, 0.36F, 0.0455F, 0.47F, -0.07F, 0.5F, -0.07F,
            0.6F, -0.049F, 0.82F, 0.0455F, 0.86F, 0.0455F, 0.97F, -0.07F, 1.0F, -0.07F
        },
        {
            5.0F, 5.0F, 0.0F, 0.0F, -0.28F, 0.1F, -0.196F, 0.32F, 0.182F, 0.36F, 0.182F, 0.47F, -0.28F, 0.5F, -0.28F,
            0.6F, -0.196F, 0.82F, 0.182F, 0.86F, 0.182F, 0.97F, -0.28F, 1.0F, -0.28F
        },
        {2.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.25F, 0.035F, 0.5F, 0.0F, 0.75F, 0.035F, 1.0F, 0.0F}
    };
    private static final float[][] SCAN = {
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.28F, 1.0F, 0.28F},
        {6.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, -0.2F, 1.0F, -0.2F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.3F, 1.0F, 0.3F},
        {7.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.24F, -0.16F, 0.6F, 0.16F, 0.88F, 0.0F, 1.0F, 0.0F},
        {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.025F, 1.0F, 0.025F}
    };
    private static final float[][] STRIKE = {
        {5.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.38F, 2.0F, 0.6F, 2.0F, 1.0F, 1.5F},
        {6.0F, 0.0F, 0.0F, 0.0F, -0.2F, 0.38F, -1.15F, 0.6F, -1.15F, 1.0F, -0.85F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.3F, 0.38F, -0.25F, 0.6F, -0.25F, 1.0F, -0.1F},
        {1.0F, 0.0F, 0.0F, 0.0F, 0.025F, 0.38F, 0.13F, 0.6F, 0.13F, 1.0F, 0.08F},
        {1.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.38F, 0.75F, 0.6F, 0.75F, 1.0F, 0.45F},
        {5.0F, 5.0F, 0.0F, 0.0F, 0.0F, 0.38F, -2.0F, 0.6F, -2.0F, 1.0F, -1.2F}
    };
    private static final float[][] RECOVER_STRIKE = {
        {5.0F, 0.0F, 0.0F, 0.0F, 1.5F, 0.45F, 0.62F, 0.78F, 0.08F, 1.0F, 0.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, -0.85F, 0.45F, -0.38F, 0.78F, -0.05F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, -0.1F, 0.26F, -0.05F, 0.52F, -0.48F, 0.72F, -0.1F, 0.88F, 0.08F, 1.0F, 0.0F},
        {19.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.38F, 0.1F, 0.68F, 0.12F, 0.85F, 0.0F, 1.0F, 0.0F},
        {1.0F, 0.0F, 0.0F, 0.0F, 0.08F, 0.45F, 0.035F, 1.0F, 0.0F},
        {1.0F, 4.0F, 0.0F, 0.0F, 0.45F, 0.45F, 0.18F, 1.0F, 0.0F},
        {5.0F, 5.0F, 0.0F, 0.0F, -1.2F, 0.45F, -0.45F, 1.0F, 0.0F}
    };
    private static final float[][] RECOVER_SCAN = {
        {5.0F, 0.0F, 0.0F, 0.0F, 0.28F, 1.0F, 0.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, -0.2F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.3F, 1.0F, 0.0F},
        {1.0F, 0.0F, 0.0F, 0.0F, 0.025F, 1.0F, 0.0F}
    };
    private static final float[][] PREEN = {
        {1.0F, 3.0F, 1.0F, 0.0F, 0.0F, 0.2F, -0.3F, 0.78F, -0.3F, 1.0F, 0.0F},
        {1.0F, 2.0F, 1.0F, 0.0F, 0.0F, 0.2F, -0.035F, 0.78F, -0.035F, 1.0F, 0.0F},
        {5.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.28F, -2.3307439F, 0.8F, -2.3307439F, 1.0F, 0.0F},
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.3325729F, 0.8F, 0.3325729F, 1.0F, 0.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.0F, 0.8F, 0.0F, 1.0F, 0.0F},
        {
            7.0F,
            0.0F,
            0.0F,
            0.0F,
            0.0F,
            0.28F,
            0.58F,
            0.38F,
            0.6716038F,
            0.47F,
            0.56F,
            0.56F,
            0.6716038F,
            0.65F,
            0.58F,
            0.74F,
            0.6716038F,
            0.82F,
            0.58F,
            1.0F,
            0.0F
        },
        {3.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.25F, -0.32F, 0.8F, -0.32F, 1.0F, 0.0F},
        {4.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.25F, 0.12F, 0.8F, 0.12F, 1.0F, 0.0F},
        {2.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.25F, -0.08F, 0.8F, -0.08F, 1.0F, 0.0F}
    };
    private static final float[][] STRETCH = {
        {3.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.28F, -1.15F, 0.68F, -1.15F, 1.0F, 0.0F},
        {4.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.32F, 1.15F, 0.72F, 1.15F, 1.0F, 0.0F},
        {3.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.32F, 0.19F, 0.7F, 0.19F, 1.0F, 0.0F},
        {4.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.19F, 0.7F, -0.19F, 1.0F, 0.0F},
        {3.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.13F, 0.7F, -0.13F, 1.0F, 0.0F},
        {4.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.13F, 0.7F, -0.13F, 1.0F, 0.0F},
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.18F, 0.7F, -0.18F, 1.0F, 0.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, 0.22F, 0.7F, 0.22F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.04F, 0.7F, -0.04F, 1.0F, 0.0F},
        {2.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, 0.2F, 0.7F, 0.2F, 1.0F, 0.0F},
        {2.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.12F, 0.7F, -0.12F, 1.0F, 0.0F},
        {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.32F, -0.03F, 0.7F, -0.03F, 1.0F, 0.0F}
    };
    private static final float[][] SHAKE = {
        {1.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.09F, 0.34F, -0.09F, 0.5F, 0.075F, 0.66F, -0.06F, 0.8F, 0.03F, 1.0F, 0.0F
        },
        {5.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.18F, -0.1F, 0.34F, 0.1F, 0.5F, -0.08F, 0.66F, 0.06F, 0.8F, -0.03F, 1.0F, 0.0F},
        {7.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.2F, 0.34F, -0.2F, 0.5F, 0.17F, 0.66F, -0.12F, 0.8F, 0.06F, 1.0F, 0.0F},
        {
            3.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.18F, -0.38F, 0.34F, -0.12F, 0.5F, -0.32F, 0.66F, -0.1F, 0.8F, -0.18F, 1.0F,
            0.0F
        },
        {13.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.2F, 0.34F, -0.1F, 0.5F, 0.18F, 0.66F, -0.08F, 0.8F, 0.1F, 1.0F, 0.0F},
        {15.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.18F, -0.2F, 0.34F, 0.1F, 0.5F, -0.18F, 0.66F, 0.08F, 0.8F, -0.1F, 1.0F, 0.0F},
        {4.0F, 2.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.12F, 0.34F, 0.38F, 0.5F, 0.1F, 0.66F, 0.32F, 0.8F, 0.1F, 1.0F, 0.0F},
        {2.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.18F, -0.22F, 0.34F, 0.22F, 0.5F, -0.18F, 0.66F, 0.12F, 0.8F, -0.06F, 1.0F, 0.0F
        },
        {2.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.12F, 0.34F, -0.1F, 0.5F, 0.08F, 0.66F, -0.06F, 0.8F, 0.03F, 1.0F, 0.0F}
    };
    private static final float[][] FLIGHT_STANCE = {
        {1.0F, 0.0F, 0.0F, 0.0F, 0.7F, 1.0F, 0.7F},
        {5.0F, 0.0F, 0.0F, 0.0F, -1.0F, 1.0F, -1.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, 0.45F, 1.0F, 0.45F},
        {7.0F, 0.0F, 0.0F, 0.0F, -0.15F, 1.0F, -0.15F},
        {2.0F, 0.0F, 0.0F, 0.0F, 0.45F, 1.0F, 0.45F},
        {8.0F, 0.0F, 0.0F, 0.0F, 1.3F, 1.0F, 1.3F},
        {9.0F, 0.0F, 0.0F, 0.0F, 1.3F, 1.0F, 1.3F},
        {8.0F, 4.0F, 0.0F, 0.0F, -1.0F, 1.0F, -1.0F},
        {9.0F, 4.0F, 0.0F, 0.0F, -1.0F, 1.0F, -1.0F},
        {27.0F, 0.0F, 0.0F, 0.0F, 0.5F, 1.0F, 0.5F},
        {31.0F, 0.0F, 0.0F, 0.0F, 0.5F, 1.0F, 0.5F}
    };
    private static final float[][] FEED = {
        {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.08F, 0.72F, 0.08F, 1.0F, 0.0F},
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.65F, 0.45F, 0.55F, 0.62F, 0.68F, 0.8F, 0.35F, 1.0F, 0.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.1F, 0.72F, 0.1F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.28F, 0.56F, 0.45F, 0.68F, 0.62F, 0.52F, 0.8F, 0.2F, 1.0F, 0.0F},
        {19.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.24F, 0.12F, 0.64F, 0.12F, 0.82F, 0.0F, 1.0F, 0.0F}
    };
    private static final float[][] BUILD = {
        {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.18F, 0.06F, 0.82F, 0.06F, 1.0F, 0.0F},
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.22F, 0.62F, 0.36F, 0.28F, 0.52F, 0.66F, 0.66F, 0.28F, 0.8F, 0.62F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.22F, 0.4F, 0.36F, 0.12F, 0.52F, 0.42F, 0.66F, 0.12F, 0.8F, 0.4F, 1.0F, 0.0F},
        {19.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.2F, 0.1F, 0.3F, 0.0F, 0.48F, 0.1F, 0.58F, 0.0F, 0.76F, 0.1F, 1.0F, 0.0F}
    };
    private static final float[][] WATCH = {
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.22F, -0.14F, 0.72F, -0.14F, 1.0F, 0.0F},
        {5.0F, 4.0F, 0.0F, 0.0F, 0.0F, 0.22F, -0.35F, 0.72F, -0.35F, 1.0F, 0.0F},
        {6.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.22F, -0.04F, 0.72F, -0.04F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.22F, 0.18F, 0.72F, 0.18F, 1.0F, 0.0F},
        {5.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.25F, 0.16F, 0.42F, 0.16F, 0.63F, -0.13F, 0.78F, -0.13F, 1.0F, 0.0F},
        {7.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.25F, 0.55F, 0.42F, 0.55F, 0.63F, -0.48F, 0.78F, -0.48F, 1.0F, 0.0F},
        {7.0F, 2.0F, 1.0F, 0.0F, 0.0F, 0.28F, 0.16F, 0.42F, 0.16F, 0.65F, -0.12F, 0.78F, -0.12F, 1.0F, 0.0F},
        {2.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.35F, 0.06F, 0.65F, -0.03F, 1.0F, 0.0F}
    };
    private static final float[][] BILL_WIPE = {
        {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.2F, 0.035F, 0.8F, 0.035F, 1.0F, 0.0F},
        {5.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.24F, 0.48F, 0.78F, 0.48F, 1.0F, 0.0F},
        {5.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.24F, 0.64F, 0.36F, 0.36F, 0.48F, 0.68F, 0.6F, 0.36F, 0.74F, 0.62F, 1.0F, 0.0F},
        {7.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.24F, 0.38F, 0.78F, 0.38F, 1.0F, 0.0F},
        {7.0F, 2.0F, 1.0F, 0.0F, 0.0F, 0.24F, 0.22F, 0.78F, 0.22F, 1.0F, 0.0F},
        {7.0F, 1.0F, 1.0F, 0.0F, 0.0F, 0.24F, 0.16F, 0.36F, -0.1F, 0.48F, 0.16F, 0.6F, -0.1F, 0.74F, 0.12F, 1.0F, 0.0F}
    };
    private static final float[] BLINK = {
        0.0F, 0.0F, 0.2F, 0.0F, 0.215F, 1.0F, 0.235F, 0.0F, 0.67F, 0.0F, 0.685F, 1.0F, 0.705F, 0.0F, 1.0F, 0.0F
    };
    private static final float[] GAIT_PITCH = {
        0.0F, -0.34F, 0.25F, 0.0F, 0.5F, 0.34F, 0.68F, 0.1F, 0.84F, -0.36F, 1.0F, -0.34F
    };
    private static final float[] GAIT_LIFT = {
        0.0F, 0.0F, 0.5F, 0.0F, 0.65F, 2.45F, 0.8F, 2.02F, 0.94F, 0.24F, 1.0F, 0.0F
    };
    private static final float[] GAIT_SHIN = {
        0.0F, 0.0F, 0.5F, 0.0F, 0.68F, -0.43F, 0.82F, -0.42F, 0.95F, -0.06F, 1.0F, 0.0F
    };
    private static final float[] GAIT_TARSUS = {
        0.0F, 0.0F, 0.5F, 0.0F, 0.68F, 1.21F, 0.82F, 1.07F, 0.95F, 0.14F, 1.0F, 0.0F
    };
    private static final float[] GAIT_SWING = {0.0F, 0.0F, 0.5F, 0.0F, 0.6F, 1.0F, 0.9F, 1.0F, 1.0F, 0.0F};
    private static final float[] GAIT_TOE = {0.0F, 0.0F, 0.5F, 0.0F, 0.68F, -0.34F, 0.82F, -0.41F, 1.0F, 0.0F};
    private static final float[] FLAP = {0.0F, -1.45F, 0.2F, -2.2F, 0.48F, -0.85F, 0.72F, -1.42F, 1.0F, -1.45F};
    private static final float[] TAKEOFF_FLAP = {0.0F, -2.35F, 0.17F, -2.6F, 0.5F, -0.24F, 0.66F, -0.42F, 1.0F, -2.35F};
    private static final float[] TAKEOFF_CROUCH = {0.0F, 0.0F, 0.1F, 0.9F, 0.23F, 0.0F, 1.0F, 0.0F};
    private static final float[] LANDING_CROUCH = {0.0F, 0.0F, 0.46F, 0.0F, 0.56F, 0.8F, 0.84F, 0.0F, 1.0F, 0.0F};

    private HeronAnimation() {}

    /** Mutable buffer: the renderer reuses one per model instead of allocating per frame. */
    public static final class Pose {
        private final float[] values = new float[PART_COUNT * 9];

        public Pose() {
            reset();
        }

        private void reset() {
            Arrays.fill(values, 0.0F);
            for (int part = 0; part < PART_COUNT; part++) {
                values[part * 9 + SCALE_X] = 1.0F;
                values[part * 9 + SCALE_Y] = 1.0F;
                values[part * 9 + SCALE_Z] = 1.0F;
            }
        }

        public float get(int part, int channel) {
            return values[part * 9 + channel];
        }

        public void copyFrom(Pose other) {
            System.arraycopy(other.values, 0, values, 0, values.length);
        }

        public void blendFrom(Pose from, float amount) {
            amount = clamp(amount);
            for (int i = 0; i < values.length; i++) values[i] = from.values[i] + (values[i] - from.values[i]) * amount;
        }

        private void add(int part, int channel, float value) {
            values[part * 9 + channel] += value;
        }

        private void set(int part, int channel, float value) {
            values[part * 9 + channel] = value;
        }
    }

    public static int duration(int phase) {
        return switch (phase) {
            case SCANNING -> SCAN_TICKS;
            case STRIKING -> STRIKE_TICKS;
            case RECOVERING -> RECOVERY_TICKS;
            case PREENING -> PREEN_TICKS;
            case STRETCHING -> STRETCH_TICKS;
            case SHAKING -> SHAKE_TICKS;
            case TAKEOFF -> TAKEOFF_TICKS;
            case FLYING -> FLIGHT_CYCLE_TICKS;
            case LANDING -> LANDING_TICKS;
            case RESTING, SLEEPING, SHELTERING -> REST_CYCLE_TICKS;
            case FEEDING -> FEED_TICKS;
            case BUILDING -> BUILD_TICKS;
            case WATCHING -> WATCH_TICKS;
            case BILL_WIPING -> BILL_WIPE_TICKS;
            default -> 1;
        };
    }

    public static Pose sample(
            int phase,
            float phaseTicks,
            float timeTicks,
            int visualSeed,
            float limbAngle,
            float limbDistance,
            float headYaw,
            float headPitch,
            boolean recoveryFromStrike) {
        Pose out = new Pose();
        fill(
                out,
                phase,
                phaseTicks,
                timeTicks,
                visualSeed,
                limbAngle,
                limbDistance,
                headYaw,
                headPitch,
                recoveryFromStrike);
        return out;
    }

    /** Pure action deltas, also useful for animation-boundary regression tests. */
    public static Pose actionPose(int phase, float phaseTicks, boolean recoveryFromStrike) {
        Pose out = new Pose();
        calculate(out, phase, phaseTicks, 0, 0, 0, 0, 0, 0, recoveryFromStrike, false);
        return out;
    }

    public static void fill(
            Pose out,
            int phase,
            float phaseTicks,
            float timeTicks,
            int visualSeed,
            float limbAngle,
            float limbDistance,
            float headYaw,
            float headPitch,
            boolean recoveryFromStrike) {
        calculate(
                out,
                phase,
                phaseTicks,
                timeTicks,
                visualSeed,
                limbAngle,
                limbDistance,
                headYaw,
                headPitch,
                recoveryFromStrike,
                true);
    }

    private static void calculate(
            Pose out,
            int phase,
            float phaseTicks,
            float timeTicks,
            int visualSeed,
            float limbAngle,
            float limbDistance,
            float headYaw,
            float headPitch,
            boolean recoveryFromStrike,
            boolean base) {
        out.reset();
        out.set(STANCE, SCALE_X, 0.8F);
        out.set(STANCE, SCALE_Y, 0.8F);
        out.set(STANCE, SCALE_Z, 0.8F);
        out.set(EYELID_LEFT, SCALE_Z, 12.5F);
        out.set(EYELID_RIGHT, SCALE_Z, 12.5F);
        float progress = clamp(phaseTicks / duration(phase));
        float action = actionWeight(phase, progress);
        float moving = clamp(limbDistance * 5.0F);
        // Bound the UUID offset before converting to a float; huge seeds must not
        // erase the small time increments responsible for visible idle motion.
        float idle = positiveModulo(timeTicks + Math.floorMod(visualSeed, 997), 160.0F) / 160.0F;
        float side = Math.floorMod(visualSeed, 2) == 0 ? 1.0F : -1.0F;
        if (base) {
            apply(out, IDLE_POSE, idle, 1.0F - action, 1.0F);
            float attention = phase == RESTING || phase == SHELTERING ? 1.0F - 0.70F * action : 1.0F - action;
            out.add(ATLAS, YAW, clamp(headYaw, -0.65F, 0.65F) * attention);
            out.add(ATLAS, PITCH, clamp(headPitch, -0.18F, 0.22F) * attention);
        }
        float blink = base ? sampleTrack(idle, BLINK, 0) : 0.0F;
        if (phase == SLEEPING) blink = Math.max(blink, action);
        out.add(EYELID_LEFT, SCALE_Y, 11.5F * blink);
        out.add(EYELID_RIGHT, SCALE_Y, 11.5F * blink);
        float[][] clip =
                switch (phase) {
                    case SCANNING -> SCAN;
                    case STRIKING -> STRIKE;
                    case RECOVERING -> recoveryFromStrike ? RECOVER_STRIKE : RECOVER_SCAN;
                    case PREENING -> PREEN;
                    case STRETCHING -> STRETCH;
                    case SHAKING -> SHAKE;
                    case FEEDING -> FEED;
                    case BUILDING -> BUILD;
                    case WATCHING -> WATCH;
                    case BILL_WIPING -> BILL_WIPE;
                    default -> null;
                };
        if (clip != null) apply(out, clip, progress, 1.0F, side);
        if (phase == PREENING && side < 0.0F) {
            float left = out.get(SHOULDER_LEFT, ROLL), right = out.get(SHOULDER_RIGHT, ROLL);
            out.set(SHOULDER_LEFT, ROLL, -right);
            out.set(SHOULDER_RIGHT, ROLL, -left);
        }
        float air = phase == TAKEOFF || phase == FLYING || phase == LANDING ? action : 0.0F;
        float legAir = air;
        if (air > 0.0F) {
            legAir = airborneStance(out, phase, progress, air);
            float roll = wingRoll(phase, phaseTicks, timeTicks, visualSeed, progress);
            orientFlightWing(out, SHOULDER_LEFT, INNER_WING_LEFT, roll * air, air, 1.0F);
            orientFlightWing(out, SHOULDER_RIGHT, INNER_WING_RIGHT, -roll * air, air, -1.0F);
            // Rising speed of the wings (radians per tick) drives the flex at the wrists.
            // Only the clocks move; blend weights stay at this moment so phase handoffs match exactly.
            float rising = wingRoll(phase, phaseTicks - 0.5F, timeTicks - 0.5F, visualSeed, progress)
                    - wingRoll(phase, phaseTicks + 0.5F, timeTicks + 0.5F, visualSeed, progress);
            flexWingHands(out, rising, air);
            // The tail fan folds in line with the tail over takeoff and spreads again as a brake for landing.
            float fold =
                    air * (phase == TAKEOFF ? progress : phase == LANDING ? 1.0F - smooth(progress / 0.40F) : 1.0F);
            out.add(TAIL_FAN_LEFT, PITCH, TAIL_FLIGHT_FOLD * fold);
            out.add(TAIL_FAN_RIGHT, PITCH, TAIL_FLIGHT_FOLD * fold);
            if (phase == TAKEOFF || phase == LANDING) {
                float crouch = sampleTrack(progress, phase == TAKEOFF ? TAKEOFF_CROUCH : LANDING_CROUCH, 0);
                out.add(TRUNK, Y, crouch);
                out.add(HIP_LEFT, PITCH, -0.14F * crouch);
                out.add(HIP_RIGHT, PITCH, -0.14F * crouch);
            }
        }
        if (phase == RESTING || phase == SLEEPING) {
            int leg = side > 0.0F ? HIP_LEFT : HIP_RIGHT;
            out.add(leg, PITCH, -0.60F * action);
            out.add(leg, Y, -2.2F * action);
            out.add(side > 0.0F ? TARSUS_LEFT : TARSUS_RIGHT, PITCH, 2.3F * action);
            // The tucked foot curls its toes in under it as it settles into the belly feathers.
            float curl = action * action;
            out.add(side > 0.0F ? TOES_LEFT : TOES_RIGHT, PITCH, REST_TOE_CURL_FRONT * curl);
            out.add(side > 0.0F ? HIND_TOE_LEFT : HIND_TOE_RIGHT, PITCH, REST_TOE_CURL_HIND * curl);
            out.add(TRUNK, X, -0.4F * side * action);
            out.add(TRUNK, ROLL, -0.025F * side * action);
            out.add(TRUNK, Y, -0.06F * (float) Math.sin(timeTicks * Math.PI / 40.0F) * action);
            if (phase == SLEEPING) {
                // Neck folded back into the shoulder feathers, head along the flank with the bill pointing back,
                // tucked under that side's wing, which rolls out a little and stands slightly off the body.
                // Staged so nothing passes through the wing or body on the way in: the neck folds back first, the
                // head turns aside a little later, and the wing lifts early, briefly higher, then settles.
                float fold = Math.min(1.0F, action * 1.1F), turn = clamp((action - 0.2F) / 0.8F);
                float lift = Math.min(1.0F, action * 2.0F) + 4.0F * action * (1.0F - action);
                out.add(NECK_ROOT, PITCH, SLEEP_NECK_ROOT_PITCH * fold);
                out.add(NECK_ROOT, YAW, SLEEP_NECK_ROOT_YAW * side * turn);
                out.add(NECK_KINK, PITCH, SLEEP_NECK_KINK_PITCH * fold);
                out.add(NECK_KINK, YAW, SLEEP_NECK_KINK_YAW * side * turn);
                out.add(ATLAS, PITCH, SLEEP_ATLAS_PITCH * fold);
                out.add(ATLAS, YAW, SLEEP_ATLAS_YAW * side * turn);
                out.add(ATLAS, ROLL, SLEEP_ATLAS_ROLL * side * turn);
                int wing = side > 0.0F ? SHOULDER_LEFT : SHOULDER_RIGHT;
                out.add(wing, ROLL, SLEEP_WING_ROLL * side * lift);
                out.add(wing, X, SLEEP_WING_OUT * side * lift);
            }
        }
        if (phase == SHELTERING) {
            // Shelter can legitimately last for a whole storm. Continue quiet
            // breathing, alert head turns and a small feather adjustment after
            // the phase timer has saturated; keep both feet on their contacts.
            float clock = idle * (float) (Math.PI * 2);
            float breathing = (float) Math.sin(clock * 2);
            out.add(TRUNK, Y, (0.6F + 0.08F * breathing) * action);
            out.add(NECK_ROOT, PITCH, (0.45F + 0.025F * breathing) * action);
            out.add(ATLAS, PITCH, (0.25F - 0.025F * breathing) * action);
            out.add(ATLAS, YAW, 0.13F * (float) Math.sin(clock) * action);
            out.add(ATLAS, ROLL, 0.025F * (float) Math.cos(clock) * action);
            float feathers = (0.14F + 0.012F * breathing) * action;
            out.add(SHOULDER_LEFT, ROLL, -feathers);
            out.add(SHOULDER_RIGHT, ROLL, feathers);
        }
        float gait = positiveModulo(limbAngle * 0.22F, 1.0F);
        moving *= 1.0F - 0.85F * action;
        if (phase >= TAKEOFF) moving *= 1.0F - action;
        if (moving > 0.0F) {
            if (base) {
                for (float[] track : IDLE_POSE) {
                    int part = (int) track[0];
                    if (part == HIP_LEFT
                            || part == HIP_RIGHT
                            || part == TRUNK
                            || (part == NECK_ROOT || part == ATLAS) && (int) track[1] == PITCH) {
                        out.add(part, (int) track[1], -sampleTrack(idle, track, 3) * (1.0F - action) * moving);
                    }
                }
            }
            applyLeg(out, HIP_LEFT, gait, moving);
            applyLeg(out, HIP_RIGHT, positiveModulo(gait + 0.5F, 1.0F), moving);
            apply(out, GAIT_BODY, gait, moving, 1.0F);
        }
        // The neck now inherits torso motion through its empty parent control.
        float rest = phase == RESTING || phase == SLEEPING ? action : 0.0F;
        keepFootPlanted(
                out,
                HIP_LEFT,
                (1.0F - legAir)
                        * (side > 0.0F ? 1.0F - rest : 1.0F)
                        * (1.0F - sampleTrack(gait, GAIT_SWING, 0) * moving));
        keepFootPlanted(
                out,
                HIP_RIGHT,
                (1.0F - legAir)
                        * (side < 0.0F ? 1.0F - rest : 1.0F)
                        * (1.0F - sampleTrack(positiveModulo(gait + .5F, 1), GAIT_SWING, 0) * moving));
    }

    /**
     * Body, neck, tail and legs off the ground; returns how far the feet have left it (0 planted, 1 airborne).
     * Each part blends flight's stance (FLIGHT_STANCE) with the reach for the ground (REACH_*) by its own
     * weights. Take-off: the body tilts forward in two stages as it climbs, the neck stretches out and then
     * folds back, and the legs hang below until they swing back to trail. Landing: everything reaches for the
     * ground by touchdown, halfway through, where HeronEntity's braking descent puts the bird on it.
     */
    private static float airborneStance(Pose out, int phase, float progress, float air) {
        float trunk, neck, legs, reachTrunk, reachNeck, reachLegs, dangle, toes, legAir;
        if (phase == TAKEOFF) {
            float lift = smooth((progress - 0.20F) / 0.15F), trail = smooth((progress - 0.40F) / 0.50F);
            float stretch = smooth((progress - 0.08F) / 0.20F), retract = smooth((progress - 0.55F) / 0.40F);
            trunk = 0.45F * smooth((progress - 0.12F) / 0.30F) + 0.55F * smooth((progress - 0.50F) / 0.45F);
            neck = retract;
            legs = trail;
            reachTrunk = 0.0F;
            reachNeck = stretch * (1.0F - retract);
            reachLegs = 0.0F;
            dangle = lift * (1.0F - trail);
            toes = lift;
            legAir = lift;
        } else if (phase == LANDING) {
            float flare = smooth(progress / 0.42F), reach = smooth((progress - 0.05F) / 0.35F);
            trunk = neck = (1.0F - flare) * air;
            legs = (1.0F - reach) * air;
            reachTrunk = reachNeck = flare * air;
            reachLegs = reach * air;
            dangle = 0.0F;
            toes = (1.0F - reach) * air;
            legAir = (1.0F - smooth((progress - 0.42F) / 0.08F)) * air;
        } else {
            trunk = neck = legs = toes = legAir = air;
            reachTrunk = reachNeck = reachLegs = dangle = 0.0F;
        }
        for (float[] track : FLIGHT_STANCE) {
            int part = (int) track[0];
            float weight = part == HIP_LEFT || part == HIP_RIGHT || part == TARSUS_LEFT || part == TARSUS_RIGHT
                    ? legs
                    : part == NECK_ROOT || part == NECK_KINK || part == ATLAS ? neck : trunk;
            out.add(part, (int) track[1], sampleTrack(0.0F, track, 3) * weight);
        }
        out.add(TRUNK, PITCH, REACH_TRUNK * reachTrunk);
        out.add(RUMP, PITCH, REACH_RUMP * reachTrunk);
        out.add(NECK_ROOT, PITCH, REACH_NECK_ROOT * reachNeck);
        out.add(NECK_KINK, PITCH, REACH_NECK_KINK * reachNeck);
        out.add(ATLAS, PITCH, REACH_ATLAS * reachNeck);
        // Flight's neck holds the bill level on the tilted body; while the body tilts ahead of it, so does the head.
        out.add(ATLAS, PITCH, -FLIGHT_TRUNK_PITCH * (trunk - neck));
        float swing = REACH_LEG * reachLegs + REACH_DANGLE * dangle;
        // Toes close along the shank in the air; planted again they lie flat under a leg still reaching forward.
        float flat = -swing * (1.0F - legAir);
        out.add(HIP_LEFT, PITCH, swing);
        out.add(HIP_RIGHT, PITCH, swing);
        out.add(TOES_LEFT, PITCH, TOE_TRAIL_FRONT * toes + flat);
        out.add(TOES_RIGHT, PITCH, TOE_TRAIL_FRONT * toes + flat);
        out.add(HIND_TOE_LEFT, PITCH, TOE_TRAIL_HIND * toes + flat);
        out.add(HIND_TOE_RIGHT, PITCH, TOE_TRAIL_HIND * toes + flat);
        return legAir;
    }

    /** Compensate the torso rotation before spreading the wings in world-horizontal space.
     * Simply subtracting the mesh pitch on the rolled parent was wrong because rotations do not commute.
     */
    /** Wing elevation about the shoulder in flight; more negative is higher. */
    private static float wingRoll(int phase, float phaseTicks, float timeTicks, int visualSeed, float progress) {
        float cycle = positiveModulo(timeTicks + Math.floorMod(visualSeed, 997), 160.0F) / 160.0F;
        float glide = smooth((cycle - 0.45F) / 0.10F) * (1.0F - smooth((cycle - 0.86F) / 0.14F));
        float flap = sampleTrack(
                positiveModulo(timeTicks + Math.floorMod(visualSeed, 997), FLIGHT_CYCLE_TICKS) / FLIGHT_CYCLE_TICKS,
                FLAP,
                0);
        float level = -(float) Math.PI / 2;
        float roll = level + (flap - level) * (1.0F - glide);
        if (phase == TAKEOFF) {
            float power = sampleTrack(positiveModulo(Math.max(0.0F, phaseTicks - 2.0F), 6.0F) / 6.0F, TAKEOFF_FLAP, 0);
            float handoff = smooth((progress - 0.80F) / 0.20F);
            roll = power + (roll - power) * handoff;
        }
        if (phase == LANDING) {
            // Quick braking strokes tied to the descent, never the cruise glide clock: from wings raised,
            // ending raised at touchdown (tick 10), where they stay as they fold.
            float brake = level - .72F * (float) Math.cos(Math.min(phaseTicks, 10.0F) * Math.PI * 2.0 / 5.0);
            float blend = smooth(progress / .10F);
            roll += (brake - roll) * blend;
        }
        return roll;
    }

    /**
     * Bends each wing at the wrist: folded back and drooping while the wing rises,
     * extended with the tips flicking up as a downstroke ends, and gently bowed
     * when gliding, so the wings never move as flat boards.
     */
    private static void flexWingHands(Pose out, float rising, float air) {
        float fold = smooth(rising / HAND_FOLD_RATE);
        float flick = smooth(-rising / HAND_FLICK_RATE);
        float bow = HAND_GLIDE_BOW * (1.0F - smooth(Math.abs(rising) / HAND_STILL_RATE));
        float droop = (HAND_FOLD_DROOP * fold - HAND_FLICK_LIFT * flick + bow) * air;
        float sweep = HAND_FOLD_SWEEP * fold * air;
        out.add(OUTER_WING_LEFT, ROLL, droop);
        out.add(OUTER_WING_RIGHT, ROLL, -droop);
        out.add(OUTER_WING_LEFT, PITCH, sweep);
        out.add(OUTER_WING_RIGHT, PITCH, sweep);
    }

    private static void orientFlightWing(Pose out, int joint, int shape, float spread, float air, float mirror) {
        double trunk = out.get(TRUNK, PITCH), c = Math.cos(trunk), s = Math.sin(trunk);
        double cr = Math.cos(spread), sr = Math.sin(spread);
        // Z-Y-X Euler decomposition of Rx(-trunkPitch) * Rz(spread).
        out.set(joint, PITCH, (float) Math.atan2(-s * cr, c));
        out.set(joint, YAW, (float) Math.asin(Math.max(-1, Math.min(1, s * sr))));
        out.set(joint, ROLL, (float) Math.atan2(c * sr, cr));
        // Cancelling every rest angle leaves the wing as modelled, hanging straight down the shoulder;
        // the joint then spreads it.
        out.add(shape, PITCH, -WING_REST_PITCH * air);
        out.add(shape, YAW, -WING_REST_YAW * mirror * air);
        out.add(shape, ROLL, -WING_REST_ROLL * mirror * air);
    }

    private static void applyLeg(Pose out, int part, float progress, float amount) {
        out.add(part, PITCH, sampleTrack(progress, GAIT_PITCH, 0) * amount);
        out.add(part, Y, -sampleTrack(progress, GAIT_LIFT, 0) * amount);
        boolean left = part == HIP_LEFT;
        float shin = sampleTrack(progress, GAIT_SHIN, 0) * amount,
                tarsus = sampleTrack(progress, GAIT_TARSUS, 0) * amount;
        out.add(left ? SHIN_LEFT : SHIN_RIGHT, PITCH, shin);
        out.add(left ? TARSUS_LEFT : TARSUS_RIGHT, PITCH, tarsus);
        float toe = -(out.get(part, PITCH) + shin + tarsus) * (1 - sampleTrack(progress, GAIT_SWING, 0)) * amount
                + sampleTrack(progress, GAIT_TOE, 0) * amount;
        out.add(left ? TOES_LEFT : TOES_RIGHT, PITCH, toe);
        out.add(left ? HIND_TOE_LEFT : HIND_TOE_RIGHT, PITCH, toe);
    }

    private static void keepFootPlanted(Pose out, int part, float weight) {
        boolean left = part == HIP_LEFT;
        float shin = SHIN_REST_PITCH + out.get(left ? SHIN_LEFT : SHIN_RIGHT, PITCH);
        float tarsus = TARSUS_REST_PITCH + out.get(left ? TARSUS_LEFT : TARSUS_RIGHT, PITCH);
        float lowest = -Float.MAX_VALUE;
        for (float[] point : FOOT_LOCAL_POINTS) {
            boolean hind = point[0] > 0;
            int toePart = hind ? (left ? HIND_TOE_LEFT : HIND_TOE_RIGHT) : (left ? TOES_LEFT : TOES_RIGHT);
            float toe = (hind ? HIND_TOE_REST_PITCH : TOES_REST_PITCH) + out.get(toePart, PITCH);
            float y = point[1] * (float) Math.cos(toe) - point[2] * (float) Math.sin(toe) + TOE_JOINT_Y;
            float z =
                    point[1] * (float) Math.sin(toe) + point[2] * (float) Math.cos(toe) + (hind ? HIND_TOE_JOINT_Z : 0);
            float nextY = y * (float) Math.cos(tarsus) - z * (float) Math.sin(tarsus) + HOCK_Y;
            z = y * (float) Math.sin(tarsus) + z * (float) Math.cos(tarsus);
            y = nextY;
            nextY = y * (float) Math.cos(shin) - z * (float) Math.sin(shin);
            z = y * (float) Math.sin(shin) + z * (float) Math.cos(shin);
            y = nextY;
            lowest = Math.max(
                    lowest, y * (float) Math.cos(out.get(part, PITCH)) - z * (float) Math.sin(out.get(part, PITCH)));
        }
        out.add(part, Y, (FOOT_REST_Y - lowest) * weight);
    }

    private static float actionWeight(int phase, float progress) {
        return switch (phase) {
            case SCANNING -> smooth(progress / 0.28F);
            case STRIKING -> 1.0F;
            case RECOVERING -> 1.0F - smooth(progress);
            case PREENING, STRETCHING, SHAKING, FEEDING, BUILDING, WATCHING, BILL_WIPING -> smooth(progress / 0.20F)
                    * (1.0F - smooth((progress - 0.80F) / 0.20F));
            case TAKEOFF -> smooth(progress / 0.25F);
            case FLYING -> 1.0F;
            case LANDING -> 1.0F - smooth((progress - .50F) / .45F);
            case RESTING, SLEEPING, SHELTERING -> smooth(progress / 0.125F);
            default -> 0.0F;
        };
    }

    private static void apply(Pose out, float[][] tracks, float progress, float weight, float side) {
        for (float[] track : tracks) {
            out.add(
                    (int) track[0],
                    (int) track[1],
                    sampleTrack(progress, track, 3) * weight * (track[2] == 1.0F ? side : 1.0F));
        }
    }

    private static float sampleTrack(float progress, float[] points, int first) {
        progress = clamp(progress);
        for (int i = first; i + 3 < points.length; i += 2) {
            float start = points[i], end = points[i + 2];
            if (progress <= end) {
                float eased = smooth((progress - start) / (end - start));
                return points[i + 1] + (points[i + 3] - points[i + 1]) * eased;
            }
        }
        return points[points.length - 1];
    }

    private static float positiveModulo(float value, float divisor) {
        return value - (float) Math.floor(value / divisor) * divisor;
    }

    private static float clamp(float value) {
        return clamp(value, 0.0F, 1.0F);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float smooth(float value) {
        value = clamp(value);
        return value * value * (3.0F - 2.0F * value);
    }
}
