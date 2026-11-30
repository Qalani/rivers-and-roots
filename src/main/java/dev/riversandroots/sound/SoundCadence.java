package dev.riversandroots.sound;

import java.util.Random;
import java.util.UUID;

/** Per-entity, bounded audio deadlines. The animal's gameplay random stream is never consumed. */
public final class SoundCadence {
    private Random random;
    private long next = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE;

    public boolean due(long tick, UUID identity, int minimum, int variation) {
        if (minimum < 1 || variation < 0) throw new IllegalArgumentException("Invalid audio interval");
        if (random == null)
            random = new Random(identity.getMostSignificantBits()
                    ^ Long.rotateLeft(identity.getLeastSignificantBits(), 17)
                    ^ 0x415544494fL);
        // An entity recreated from NBT starts a fresh quiet interval; no offline catch-up burst.
        if (next == Long.MIN_VALUE || tick < lastTick) {
            next = tick + minimum + random.nextInt(variation + 1);
            lastTick = tick;
            return false;
        }
        lastTick = tick;
        if (tick < next) return false;
        next = tick + minimum + random.nextInt(variation + 1);
        return true;
    }

    public static float pitch(UUID identity, float centre) {
        return centre + Math.floorMod(identity.hashCode(), 17) * .0075F - .06F;
    }

    /** A packet seed selects a recorded take without advancing the world's ecology/trip RNG. */
    public static long sampleSeed(UUID identity, long tick, int eventIdHash) {
        long value = identity.getMostSignificantBits()
                ^ Long.rotateLeft(identity.getLeastSignificantBits(), 23)
                ^ tick * 0x9E3779B97F4A7C15L
                ^ eventIdHash;
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }
}
