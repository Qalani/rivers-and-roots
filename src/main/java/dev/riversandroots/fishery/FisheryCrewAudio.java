package dev.riversandroots.fishery;

import dev.riversandroots.sound.RiverSounds;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import org.jetbrains.annotations.Nullable;

/** Short server-owned voices. Audio never consumes the worker's behaviour RNG or holds up a job. */
final class FisheryCrewAudio {
    /** The tick of a rock, paper, scissors game at which the hands are shown and the result is known. */
    static final int HAND_GAME_RESULT = 58;

    enum Cue {
        GREETING,
        CHAT,
        CHEER,
        GRUMBLE,
        SURPRISED,
        HANDOVER,
        HURT,
        EFFORT,
        WHISTLE
    }

    /** Tick-counted so paused/unloaded workers neither accumulate a backlog nor replay a conversation. */
    static final class VoiceGate {
        private int remaining;

        void tick() {
            if (remaining > 0) remaining--;
        }

        void clear() {
            remaining = 0;
        }

        boolean claim(boolean urgent) {
            if (!urgent && remaining > 0) return false;
            remaining = 25;
            return true;
        }
    }

    private final Entity owner;
    private final VoiceGate voice = new VoiceGate();
    private final HandoverClock handover = new HandoverClock();
    private int idleDelay = -1;
    private int lastUnloadRustle = Integer.MIN_VALUE;

    FisheryCrewAudio(Entity owner) {
        this.owner = owner;
    }

    void tick() {
        voice.tick();
        if (idleDelay < 0) idleDelay = 200 + variation(owner.getUuid(), 0, 400);
        else if (idleDelay > 0) idleDelay--;
    }

    void idle(boolean available) {
        if (!available || idleDelay != 0 || !(owner.getWorld() instanceof ServerWorld)) return;
        // One rare, quiet thinking/chuckling sound, with distinct offsets even when an entire fleet spawns together.
        idleDelay = 380 + variation(owner.getUuid(), owner.age, 420);
        Cue cue = personality() == FisheryCrewPersonality.GRUMBLER ? Cue.GRUMBLE : Cue.CHAT;
        play(cue, .13F, false);
        rustle(.055F);
    }

    /** Beats of an idle gesture: quiet clothing rustles and foot taps, a sleepy yawn, a jolt awake, a whistle. */
    void idleGesture(int cue) {
        if (!(owner.getWorld() instanceof ServerWorld) || owner.isSilent()) return;
        switch (cue) {
            case FisheryIdleAnimation.CUE_RUSTLE -> rustle(.05F);
            case FisheryIdleAnimation.CUE_TAP -> RiverSounds.playCrew(
                    owner, RiverSounds.CREW_STEP, .06F, .98F + variation(owner.getUuid(), owner.age, 5) * .02F);
            case FisheryIdleAnimation.CUE_YAWN -> play(Cue.CHAT, .12F, .78F);
            case FisheryIdleAnimation.CUE_STARTLE -> play(Cue.SURPRISED, .13F, 1);
            case FisheryIdleAnimation.CUE_HUM -> play(Cue.CHAT, .09F, 1.12F);
            case FisheryIdleAnimation.CUE_CHUCKLE -> play(Cue.CHEER, .1F, 1);
            case FisheryIdleAnimation.CUE_GRUMBLE -> play(Cue.GRUMBLE, .1F, 1);
                // A whistle carries a little further than a hum, and show-offs whistle out loud.
            case FisheryIdleAnimation.CUE_WHISTLE -> play(
                    Cue.WHISTLE, personality() == FisheryCrewPersonality.SHOW_OFF ? .2F : .15F, 1);
            default -> {}
        }
    }

    void beginSocial() {
        voice.clear();
        handover.restore(-1, false);
    }

    void restoreHandover(int elapsed, boolean transferred) {
        handover.restore(elapsed, transferred);
    }

    void social(int type, int role, int variant, int elapsed) {
        Cue cue = socialCue(type, role, variant, elapsed, personality());
        if (cue != null) play(cue, type == FisherySocialState.CHEER ? .33F : .23F, false);
        // A material cue accompanies every visible gesture, even if a sudden interruption owns the voice.
        if (gestureTick(type, role, variant) == elapsed) rustle(type == FisherySocialState.CHEER ? .11F : .07F);
    }

    void handover(int role, int variant, int elapsed, boolean transferred) {
        if (!(owner.getWorld() instanceof ServerWorld)) return;
        int cues = handover.advance(role, variant, elapsed, transferred);
        if ((cues & HandoverClock.RUSTLE) != 0) rustle(.09F);
        if ((cues & HandoverClock.OFFER) != 0) play(Cue.EFFORT, .15F, false);
        if ((cues & HandoverClock.TRANSFER) != 0) {
            RiverSounds.playCrew(owner, RiverSounds.CREW_CARGO, .15F, 1.05F);
            play(Cue.HANDOVER, .25F, false);
        }
        if ((cues & HandoverClock.ACKNOWLEDGE) != 0) play(Cue.GREETING, .17F, false);
    }

    /** Foot contacts share the renderer's .45-radian walking phase, and require real movement. */
    void footstep(double distanceSquared) {
        if (!Double.isFinite(distanceSquared)
                || distanceSquared < .000001
                || distanceSquared > .04
                || !footContact(owner.age)) return;
        RiverSounds.playCrew(
                owner, RiverSounds.CREW_STEP, .09F, .90F + variation(owner.getUuid(), owner.age, 7) * .025F);
    }

    void unloading(int elapsed) {
        if (elapsed != 4 || (long) owner.age - lastUnloadRustle < 40) return;
        lastUnloadRustle = owner.age;
        rustle(.08F);
    }

    void delivered(int count) {
        if (count <= 0) return;
        RiverSounds.playCrew(owner, RiverSounds.CREW_CARGO, .17F, 1.08F);
        play(Cue.EFFORT, .15F, false);
    }

    void collision(int elapsed, int variant) {
        Cue cue = collisionCue(elapsed, variant);
        if (cue != null)
            play(cue, cue == Cue.SURPRISED ? .32F : cue == Cue.GRUMBLE ? .24F : .17F, cue == Cue.SURPRISED);
        int v = Math.floorMod(variant, 4);
        if (elapsed == 10 + v) rustle(.22F); // The tiny worker lands on the wooden seat.
        if (elapsed == 23 + v) rustle(.11F); // Hands and clothing shift while pushing upright.
    }

    private void rustle(float volume) {
        RiverSounds.playCrew(
                owner,
                RiverSounds.CREW_GESTURE,
                volume,
                .92F + variation(owner.getUuid(), owner.age + 713L, 9) * .015F);
    }

    boolean play(Cue cue, float volume, boolean urgent) {
        return play(cue, volume, urgent, 1);
    }

    /** An idle voice: never urgent, at a pitch relative to this worker's own voice. */
    private boolean play(Cue cue, float volume, float pitchScale) {
        return play(cue, volume, false, pitchScale);
    }

    private boolean play(Cue cue, float volume, boolean urgent, float pitchScale) {
        if (!(owner.getWorld() instanceof ServerWorld)
                || !owner.isAlive()
                || owner.isSilent()
                || owner instanceof FisherySkiffEntity hull && !hull.hasCrew()
                || !voice.claim(urgent)) return false;
        SoundEvent sound =
                switch (cue) {
                    case GREETING -> RiverSounds.CREW_GREETING;
                    case CHAT -> RiverSounds.CREW_CHAT;
                    case CHEER -> RiverSounds.CREW_CHEER;
                    case GRUMBLE -> RiverSounds.CREW_GRUMBLE;
                    case SURPRISED -> RiverSounds.CREW_SURPRISED;
                    case HANDOVER -> RiverSounds.CREW_HANDOVER;
                    case HURT -> RiverSounds.CREW_HURT;
                    case EFFORT -> RiverSounds.CREW_EFFORT;
                    case WHISTLE -> RiverSounds.CREW_WHISTLE;
                };
        float level = personality() == FisheryCrewPersonality.SHY ? volume * .75F : volume;
        float smallVariation = (variation(owner.getUuid(), owner.age + cue.ordinal() * 71, 11) - 5) * .004F;
        return RiverSounds.playCrew(
                owner, sound, level, (voicePitch(owner.getUuid(), personality()) + smallVariation) * pitchScale);
    }

    private FisheryCrewPersonality personality() {
        return owner instanceof FisherySkiffEntity boat
                ? boat.getCrewPersonality()
                : owner instanceof FisheryDockhandEntity worker
                        ? worker.getCrewPersonality()
                        : FisheryCrewPersonality.SHY;
    }

    /** Uses the existing saved identity, so a reload does not give a familiar worker a different voice. */
    static float voicePitch(UUID identity, FisheryCrewPersonality personality) {
        float base =
                switch (personality) {
                    case SHY -> 1.07F;
                    case SHOW_OFF -> 1.10F;
                    case GRUMBLER -> .92F;
                    case STORYTELLER -> 1.01F;
                };
        return base + (variation(identity, 1223, 101) - 50) * .0012F;
    }

    /** The short samples fit alternating turns; handoff speech is reserved for actual item contact. */
    static @Nullable Cue socialCue(int type, int role, int variant, int elapsed, FisheryCrewPersonality personality) {
        if (!FisherySocialState.known(type)
                || type == FisherySocialState.HANDOFF
                || elapsed < 0
                || elapsed >= FisherySocialState.duration(type, variant)) return null;
        int first = (role == FisherySocialState.INITIATOR ? 4 : 33) + Math.floorMod(variant, 4);
        boolean extraStory = role == FisherySocialState.INITIATOR
                && personality == FisheryCrewPersonality.STORYTELLER
                && type == FisherySocialState.CHAT
                && elapsed == 65 + Math.floorMod(variant, 4);
        boolean extraBanter = role == FisherySocialState.INITIATOR
                && (type == FisherySocialState.BANTER || type == FisherySocialState.SQUABBLE)
                && elapsed == 65 + Math.floorMod(variant, 4);
        if (type == FisherySocialState.HAND_GAME) {
            // Rock, paper, scissors: one calls the throw, then each reacts to the result in turn, the winner with a
            // cheer and a loser with a grumble.
            boolean starter = role == FisherySocialState.INITIATOR;
            if (elapsed == (starter ? HAND_GAME_RESULT : HAND_GAME_RESULT + 26))
                return (variant & 2) != 0 ? Cue.CHEER : Cue.GRUMBLE;
            return starter && elapsed == first ? Cue.CHAT : null;
        }
        if (elapsed != first && !extraStory && !extraBanter) return null;
        return switch (type) {
            case FisherySocialState.WAVE, FisherySocialState.HAT_TIP, FisherySocialState.NOD -> Cue.GREETING;
            case FisherySocialState.CHEER -> Cue.CHEER;
            case FisherySocialState.BANTER, FisherySocialState.SHRUG -> Cue.GRUMBLE;
            case FisherySocialState.SHOW_CATCH -> role == FisherySocialState.INITIATOR ? Cue.CHEER : Cue.CHAT;
            case FisherySocialState.MAKE_WAY -> Math.floorMod(variant, 4) == 3
                    ? Cue.EFFORT
                    : Math.floorMod(variant, 4) == 2 ? Cue.GREETING : Cue.CHAT;
            case FisherySocialState.STEP_ASIDE -> switch (Math.floorMod(variant, 4)) {
                case 0 -> Cue.SURPRISED;
                case 2 -> Cue.GRUMBLE;
                default -> Cue.GREETING;
            };
            case FisherySocialState.HUG, FisherySocialState.HIGH_FIVE -> Cue.CHEER;
            case FisherySocialState.HANDSHAKE -> Cue.GREETING;
            case FisherySocialState.SQUABBLE -> Cue.GRUMBLE;
            case FisherySocialState.PASS_LOAD -> role == FisherySocialState.INITIATOR ? Cue.EFFORT : Cue.HANDOVER;
            default -> Cue.CHAT;
        };
    }

    static int gestureTick(int type, int role, int variant) {
        if (!FisherySocialState.known(type) || type == FisherySocialState.HANDOFF) return -1;
        return (type == FisherySocialState.HAT_TIP ? 16 : 8)
                + (role == FisherySocialState.RESPONDER ? 7 : 0)
                + Math.floorMod(variant, 4);
    }

    static @Nullable Cue collisionCue(int elapsed, int variant) {
        int offset = Math.floorMod(variant, 4) * 2;
        if (elapsed == 3 + offset) return Cue.SURPRISED;
        if (elapsed == 28 + offset) return Cue.EFFORT;
        if (elapsed == 53 + offset) return Cue.GRUMBLE;
        return null;
    }

    static boolean footContact(int age) {
        return age > 0 && (int) Math.floor(age * .45 / Math.PI) != (int) Math.floor((age - 1) * .45 / Math.PI);
    }

    /** A repeated shared-clock update or reload cannot replay the physical transfer sound. */
    static final class HandoverClock {
        static final int RUSTLE = 1, OFFER = 2, TRANSFER = 4, ACKNOWLEDGE = 8;
        private int age = -1;
        private boolean transferred;

        void restore(int elapsed, boolean hasTransferred) {
            age = elapsed;
            transferred = hasTransferred;
        }

        int advance(int role, int variant, int elapsed, boolean hasTransferred) {
            if (elapsed < age) {
                restore(elapsed, hasTransferred);
                return 0;
            }
            int result = 0, v = Math.floorMod(variant, 4);
            boolean giver = role == FisherySocialState.INITIATOR;
            if (elapsed > age) {
                if (elapsed == 6 + v || !giver && elapsed == 55 + v) result |= RUSTLE;
                if (giver && elapsed == 15 + v) result |= OFFER;
                if (giver && hasTransferred && elapsed == 47 + v) result |= ACKNOWLEDGE;
            }
            if (!giver && hasTransferred && !transferred && elapsed >= FisherySocialState.HANDOFF_CONTACT_TICK)
                result |= TRANSFER;
            restore(elapsed, hasTransferred);
            return result;
        }
    }

    static boolean paddling(
            double horizontalDistanceSquared, boolean inWater, boolean docked, boolean fishing, boolean reacting) {
        return inWater
                && !docked
                && !fishing
                && !reacting
                && Double.isFinite(horizontalDistanceSquared)
                && horizontalDistanceSquared > .00004
                && horizontalDistanceSquared < .04;
    }

    /** Independent deterministic texture variation; no change to navigation, catch or personality choices. */
    static int variation(UUID identity, long tick, int bound) {
        long value = identity.getMostSignificantBits()
                ^ Long.rotateLeft(identity.getLeastSignificantBits(), 23)
                ^ tick * 0x9E3779B97F4A7C15L;
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return (int) Math.floorMod(value ^ value >>> 31, bound);
    }
}
