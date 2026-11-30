package dev.riversandroots.fishery;

import dev.riversandroots.sound.RiverSounds;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Sound-only observations of synchronized poses; this helper never advances a voyage or animation. */
final class FisherySkiffAudio {
    private final FisherySkiffEntity owner;
    private final PoseEdges edges = new PoseEdges();
    private int floatDelay = -1;
    private long pennantCycle = Long.MIN_VALUE;

    FisherySkiffAudio(FisherySkiffEntity owner) {
        this.owner = owner;
    }

    void reset() {
        edges.reset();
        floatDelay = -1;
        pennantCycle = Long.MIN_VALUE;
    }

    void tick() {
        if (!(owner.getWorld() instanceof ServerWorld world) || !owner.isAlive()) return;
        boolean moored = owner.mooringAnchor() != null;
        int cues = edges.observe(owner.rodAngle(1), owner.fishing(), moored, owner.collisionActive());
        if (floatDelay < 0) floatDelay = 60 + FisheryCrewAudio.variation(owner.getUuid(), 3124, 140);
        else if (floatDelay > 0) floatDelay--;

        // Use the same .09-radian wave and UUID phase as the actual cloth hinges. One of every
        // two complete flutters is audible; there is no per-frame cloth noise or catch-up burst.
        long cycle = pennantCycle(
                owner.age,
                owner.getUuid().getLeastSignificantBits() ^ owner.getUuid().getMostSignificantBits());
        boolean cloth =
                owner.hasPennant() && pennantCycle != Long.MIN_VALUE && cycle != pennantCycle && (cycle & 1) == 0;
        pennantCycle = cycle;
        boolean floatReady = floatDelay == 0 && !owner.collisionActive();
        if (cues == 0 && !cloth && !floatReady) return;

        BlockPos surface = BlockPos.ofFloored(owner.getX(), owner.getY() - .5, owner.getZ());
        boolean water =
                world.isChunkLoaded(surface) && world.getFluidState(surface).isIn(FluidTags.WATER);
        float pitch = 1.15F + FisheryCrewAudio.variation(owner.getUuid(), owner.age + 1240L, 11) * .018F;
        if ((cues & PoseEdges.CAST) != 0 && water) RiverSounds.playSkiff(owner, RiverSounds.SKIFF_CAST, .20F, pitch);
        if ((cues & PoseEdges.BOBBER) != 0 && water)
            RiverSounds.playSkiff(owner, RiverSounds.SKIFF_FLOAT, .10F, pitch + .14F);
        if ((cues & PoseEdges.REEL) != 0 && water) {
            // The vanilla retrieve event already raises its sample pitch by 2.4.
            // Leave room below Minecraft's pitch cap for every individual variant.
            RiverSounds.playSkiff(owner, RiverSounds.SKIFF_REEL, .20F, pitch * .88F);
            owner.socialState().audio().play(FisheryCrewAudio.Cue.EFFORT, .15F, false);
        }
        if ((cues & PoseEdges.UNMOOR) != 0) RiverSounds.playSkiff(owner, RiverSounds.SKIFF_UNMOOR, .14F, pitch);
        if (cloth) RiverSounds.playSkiff(owner, RiverSounds.SKIFF_PENNANT, .045F, .98F);
        if (floatReady) {
            // No timer accumulates pending calls while a hull is unloaded or removed from water.
            floatDelay = 120 + FisheryCrewAudio.variation(owner.getUuid(), owner.age + 6124L, 150);
            if (water) {
                RiverSounds.playSkiff(
                        owner, RiverSounds.SKIFF_FLOAT, owner.fishing() ? .055F : .04F, .92F + pitch * .12F);
                if (moored) RiverSounds.playSkiff(owner, RiverSounds.SKIFF_MOOR, .065F, 1.12F);
            }
        }
    }

    static long pennantCycle(int age, long identity) {
        double phase = ((identity ^ identity >>> 32) & 0xffff) * (Math.PI * 2 / 65536);
        return (long) Math.floor((age * .09 + phase - Math.PI / 2) / (Math.PI * 2));
    }

    /** Duplicate paused frames, collision interruptions and restored mid-casts cannot replay actions. */
    static final class PoseEdges {
        static final int CAST = 1, BOBBER = 2, REEL = 4, UNMOOR = 8;
        private boolean initialized, wasFishing, wasMoored, castArmed, retrieved;
        private float rod;

        void reset() {
            initialized = false;
        }

        int observe(float nextRod, boolean fishing, boolean moored, boolean reacting) {
            if (!Float.isFinite(nextRod)) return 0;
            if (!initialized) {
                initialized = true;
                rod = nextRod;
                wasFishing = fishing;
                wasMoored = moored;
                castArmed = nextRod < 35;
                retrieved = !fishing;
                return 0;
            }
            int result = 0;
            if (nextRod < 28) castArmed = true;
            if (!reacting && castArmed && nextRod >= 35 && nextRod > rod) {
                result |= CAST;
                castArmed = false;
                retrieved = false;
            }
            if (!reacting && fishing && !wasFishing) {
                result |= BOBBER;
                retrieved = false;
            }
            if (!reacting && !retrieved && !fishing && (wasFishing || rod >= 50 && nextRod < 50)) {
                result |= REEL;
                retrieved = true;
            }
            if (!reacting && wasMoored && !moored) result |= UNMOOR;
            rod = nextRod;
            wasFishing = fishing;
            wasMoored = moored;
            return result;
        }
    }
}
