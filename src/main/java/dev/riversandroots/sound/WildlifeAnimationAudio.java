package dev.riversandroots.sound;

import java.util.Arrays;

/**
 * Audio follows the rendered action clock. This cursor owns no movement, goals, blocks or random
 * stream. Short gestures use contact frames; held poses use quiet, bounded breathing/rustling.
 * Footsteps are dispatched by Minecraft's real step callbacks, not by this clock.
 */
public final class WildlifeAnimationAudio {
    public enum Species {
        HERON,
        BEAVER,
        VOLE
    }

    public enum Cue {
        RUSTLE(8),
        BREATH(45),
        FLAP(5),
        STEP(4),
        SWIM(20),
        EAT(36),
        NEST(12),
        BILL(8),
        GNAW(40),
        DIG(20),
        TIMBER(16),
        NIBBLE(34),
        TAIL_SLAP(10),
        SQUEAK(30),
        SNORE(80);
        final int minimumGap;

        Cue(int minimumGap) {
            this.minimumGap = minimumGap;
        }

        public long bit() {
            return 1L << ordinal();
        }
    }

    private static final Cue[] CUES = Cue.values();

    private final long[] lastCue = new long[CUES.length];
    private long lastTick = Long.MIN_VALUE, startedAt;
    private int state = -1, lastAnimationAge = -1;
    private Species species;
    private boolean positionKnown;
    private double previousX, previousY, previousZ;

    public WildlifeAnimationAudio() {
        Arrays.fill(lastCue, Long.MIN_VALUE);
    }

    /** Actual displacement only: teleports/reloads cannot manufacture dragging or foot sounds. */
    public boolean moved(double x, double y, double z) {
        double dx = x - previousX, dy = y - previousY, dz = z - previousZ;
        boolean moving = positionKnown
                && Double.isFinite(dx + dy + dz)
                && dx * dx + dz * dz > .000004
                && dx * dx + dy * dy + dz * dz < 1;
        positionKnown = Double.isFinite(x + y + z);
        previousX = x;
        previousY = y;
        previousZ = z;
        return moving;
    }

    /** Native contacts and pose cues share a small gate, preventing a duplicate splash/footfall. */
    public boolean claim(Cue cue, long tick) {
        return claim(cue, tick, cue.minimumGap);
    }

    private boolean claim(Cue cue, long tick, int minimumGap) {
        long previous = lastCue[cue.ordinal()];
        if (previous != Long.MIN_VALUE && tick >= previous && tick - previous < minimumGap) return false;
        lastCue[cue.ordinal()] = tick;
        return true;
    }

    /**
     * animationAge is the heron's synchronized phase age, or -1 for entity-local activity clocks.
     * Skipped ticks are intentionally not replayed: a reload must never release an audio backlog.
     */
    public long tick(
            Species kind,
            int nextState,
            long tick,
            int animationAge,
            int visualSeed,
            boolean wet,
            boolean moving,
            boolean recoveryFromStrike) {
        if (tick == lastTick) return 0;
        boolean rewound = lastTick != Long.MIN_VALUE && tick < lastTick;
        if (kind != species
                || nextState != state
                || rewound
                || animationAge >= 0 && lastAnimationAge >= 0 && animationAge < lastAnimationAge) {
            species = kind;
            state = nextState;
            startedAt = tick;
        }
        if (rewound) Arrays.fill(lastCue, Long.MIN_VALUE);
        long elapsed = animationAge >= 0 ? animationAge : Math.max(0, tick - startedAt);
        lastAnimationAge = animationAge;
        lastTick = tick;
        long planned =
                switch (kind) {
                    case HERON -> heron(nextState, elapsed, tick, visualSeed, wet, moving, recoveryFromStrike);
                    case BEAVER -> beaver(nextState, elapsed, tick, wet, moving);
                    case VOLE -> vole(nextState, elapsed, tick, wet, moving);
                };
        long result = 0;
        for (Cue cue : CUES)
            if ((planned & cue.bit()) != 0
                    && claim(cue, tick, kind == Species.HERON && cue == Cue.EAT ? 12 : cue.minimumGap))
                result |= cue.bit();
        return result;
    }

    private static long heron(
            int state, long age, long tick, int seed, boolean wet, boolean moving, boolean recoveryFromStrike) {
        long cues = 0;
        long visual = tick + Math.floorMod(seed, 997);
        switch (state) {
            case 0 -> { // Idle turns, blinks, feather adjustments and alternating lifted feet.
                if (age <= 1 || !moving && (cycle(visual, 160, 53) || cycle(visual, 160, 133)))
                    cues |= (wet ? Cue.SWIM : Cue.RUSTLE).bit();
                if (!moving && cycle(visual, 160, 22)) cues |= Cue.BREATH.bit();
            }
            case 1 -> {
                if (at(age, 13, 34)) cues |= Cue.RUSTLE.bit();
            } // Scan head turns.
            case 2 -> {
                if (age == 5) cues |= Cue.BILL.bit();
            } // The real strike owns its water splash.
            case 3 -> {
                if (age == 13) cues |= (recoveryFromStrike ? Cue.EAT : Cue.RUSTLE).bit();
            }
            case 4 -> {
                if (at(age, 18, 30, 42)) cues |= Cue.RUSTLE.bit();
            }
            case 5 -> {
                if (at(age, 16, 38)) cues |= Cue.FLAP.bit();
            }
            case 6 -> {
                if (at(age, 4, 13)) cues |= Cue.RUSTLE.bit();
            }
            case 7 -> { // The renderer has a six-tick power-stroke cycle after its crouch.
                if (at(age, 4, 10, 16)) cues |= Cue.FLAP.bit();
                if (age == 2) cues |= (wet ? Cue.SWIM : Cue.STEP).bit();
            }
            case 8 -> {
                long glide = Math.floorMod(visual, 160);
                if (cycle(visual, 24, 7) && (glide < 88 || glide > 137)) cues |= Cue.FLAP.bit();
                if (glide == 90) cues |= Cue.RUSTLE.bit(); // Wings settle into the quiet glide.
            }
            case 9 -> {
                if (at(age, 1, 7, 13)) cues |= Cue.FLAP.bit();
                if (age == 18) cues |= (wet ? Cue.SWIM : Cue.STEP).bit();
            }
            case 10, 11, 12 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
                if (age == 12 || cycle(tick, state == 11 ? 80 : 160, 20)) cues |= Cue.BREATH.bit();
                if (state == 12 && cycle(visual, 160, 100)) cues |= Cue.RUSTLE.bit();
            }
            case 13 -> {
                if (at(age, 11, 25)) cues |= Cue.EAT.bit();
            }
            case 14 -> {
                if (at(age, 13, 31, 48)) cues |= Cue.NEST.bit();
            }
            case 15 -> {
                if (at(age, 13, 43)) cues |= Cue.RUSTLE.bit();
            }
            case 16 -> {
                if (at(age, 12, 25, 36)) cues |= Cue.BILL.bit();
            }
            default -> {}
        }
        return cues;
    }

    private static long beaver(int state, long age, long tick, boolean wet, boolean moving) {
        long cues = 0;
        if (wet && state != 15 && state != 16 && cycle(tick, 28, 7)) cues |= Cue.SWIM.bit();
        switch (state) {
            case 0 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
                if (!moving && cycle(tick, 160, 30)) cues |= Cue.BREATH.bit();
            }
            case 1, 2, 13 -> {
                if (age <= 1) cues |= (wet ? Cue.SWIM : Cue.RUSTLE).bit();
            }
            case 3 -> {
                if (cycle(age, 42, 4)) cues |= Cue.GNAW.bit();
            }
            case 4, 10 -> {
                if (age == 3 || moving && cycle(age, 84, 3)) cues |= Cue.TIMBER.bit();
            }
            case 5 -> {
                if (age == 4 || cycle(tick, 25, 4)) cues |= Cue.DIG.bit();
            }
            case 6, 16 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
                if (age == 12 || breathing(tick, .063, state == 16 ? 1 : 2)) cues |= Cue.BREATH.bit();
            }
            case 7 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
            }
            case 8 -> {
                if (age == 3 || breathing(tick, .5, 2)) cues |= Cue.RUSTLE.bit();
            }
            case 9 -> {
                if (age == 3) cues |= Cue.TAIL_SLAP.bit();
            }
            case 11 -> {
                if (age == 3 || moving && cycle(age, 20, 3)) cues |= Cue.TIMBER.bit();
            }
            case 12 -> {
                if (age == 3) cues |= Cue.TIMBER.bit();
            } // Actual receipt has a separate contact cue.
            case 14 -> {
                if (age == 2 || moving && cycle(age, 96, 2)) cues |= Cue.RUSTLE.bit();
            }
            case 15 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
                if (cycle(age, 40, 4)) cues |= Cue.EAT.bit();
            }
            default -> {}
        }
        return cues;
    }

    private static long vole(int state, long age, long tick, boolean wet, boolean moving) {
        long cues = 0;
        if (wet && cycle(tick, 26, 4)) cues |= Cue.SWIM.bit();
        switch (state) {
            case 0 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
                if (!moving && breathing(tick, .085, 2)) cues |= Cue.BREATH.bit();
            }
            case 1, 2 -> {
                if (age <= 1) cues |= (wet ? Cue.SWIM : Cue.RUSTLE).bit();
            }
            case 3 -> {
                if (age == 3) cues |= Cue.RUSTLE.bit();
                if (age == 14 || breathing(tick, .085, 2)) cues |= Cue.BREATH.bit();
            }
            case 4 -> {
                if (age == 2 || moving && cycle(age, 80, 2)) cues |= Cue.RUSTLE.bit();
            }
            case 5 -> {
                if (age == 3) cues |= Cue.RUSTLE.bit();
                if (cycle(age, 36, 8)) cues |= Cue.NIBBLE.bit();
            }
            case 6 -> {
                if (age == 3) cues |= Cue.RUSTLE.bit();
                if (age == 15 || breathing(tick, .085, 2)) cues |= Cue.BREATH.bit();
            }
            case 7 -> {
                if (age <= 1) cues |= Cue.RUSTLE.bit();
            }
            default -> {}
        }
        return cues;
    }

    /** Complete state contract, including real step/meal callbacks outside the pose clock. */
    public static long coverage(Species kind, int state) {
        if (kind == Species.HERON)
            return switch (state) {
                case 0 -> bits(Cue.RUSTLE, Cue.BREATH, Cue.STEP, Cue.SWIM);
                case 1, 4, 6, 15 -> Cue.RUSTLE.bit();
                case 2, 16 -> Cue.BILL.bit();
                case 3 -> bits(Cue.EAT, Cue.RUSTLE);
                case 5 -> Cue.FLAP.bit();
                case 7, 9 -> bits(Cue.FLAP, Cue.STEP, Cue.SWIM);
                case 8 -> bits(Cue.FLAP, Cue.RUSTLE);
                case 10, 11, 12 -> bits(Cue.RUSTLE, Cue.BREATH);
                case 13 -> Cue.EAT.bit();
                case 14 -> Cue.NEST.bit();
                default -> 0;
            };
        if (kind == Species.BEAVER)
            return (switch (state) {
                        case 0, 6 -> bits(Cue.RUSTLE, Cue.BREATH);
                        case 1, 2, 7, 13 -> bits(Cue.RUSTLE, Cue.STEP, Cue.SWIM);
                        case 3 -> Cue.GNAW.bit();
                        case 4, 10, 11 -> bits(Cue.TIMBER, Cue.STEP, Cue.SWIM);
                        case 5 -> Cue.DIG.bit();
                        case 8 -> Cue.RUSTLE.bit();
                        case 9 -> Cue.TAIL_SLAP.bit();
                        case 12 -> Cue.TIMBER.bit();
                        case 14 -> bits(Cue.RUSTLE, Cue.STEP, Cue.SWIM);
                        case 15 -> bits(Cue.RUSTLE, Cue.EAT);
                        case 16 -> bits(Cue.RUSTLE, Cue.BREATH, Cue.SNORE);
                        default -> 0;
                    })
                    | (state >= 0 && state <= 14 ? Cue.SWIM.bit() : 0);
        return (switch (state) {
                    case 0, 3, 6 -> bits(Cue.RUSTLE, Cue.BREATH);
                    case 1, 2, 4, 7 -> bits(Cue.RUSTLE, Cue.STEP, Cue.SWIM);
                    case 5 -> bits(Cue.RUSTLE, Cue.NIBBLE);
                    default -> 0;
                })
                | (state >= 0 && state <= 7 ? Cue.SWIM.bit() : 0);
    }

    private static boolean at(long tick, int a, int b) {
        return tick == a || tick == b;
    }

    private static boolean at(long tick, int a, int b, int c) {
        return tick == a || tick == b || tick == c;
    }

    private static boolean cycle(long tick, int period, int offset) {
        return tick >= offset && Math.floorMod(tick, period) == offset;
    }

    private static boolean breathing(long tick, double frequency, int cycles) {
        double period = Math.PI * 2 * cycles;
        return Math.floor((tick * frequency - Math.PI / 2) / period)
                > Math.floor(((tick - 1) * frequency - Math.PI / 2) / period);
    }

    private static long bits(Cue... cues) {
        long result = 0;
        for (Cue cue : cues) result |= cue.bit();
        return result;
    }
}
