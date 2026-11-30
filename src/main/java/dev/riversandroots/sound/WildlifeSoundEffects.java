package dev.riversandroots.sound;

import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.vole.WaterVoleEntity;
import net.minecraft.sound.SoundEvent;

/** Species-specific colour and levels for the same finite animation cue vocabulary. */
public final class WildlifeSoundEffects {
    private static final WildlifeAnimationAudio.Cue[] CUES = WildlifeAnimationAudio.Cue.values();

    private WildlifeSoundEffects() {}

    public static void heron(HeronEntity bird, long mask) {
        if (mask == 0) return;
        for (var cue : CUES)
            if ((mask & cue.bit()) != 0) {
                SoundEvent sound;
                float volume, pitch = SoundCadence.pitch(bird.getUuid(), bird.isBaby() ? 1.2F : 1F);
                switch (cue) {
                    case RUSTLE -> {
                        sound = RiverSounds.HERON_RUSTLE;
                        volume = bird.getFishingPhase() == HeronEntity.SHAKING ? .14F : .065F;
                    }
                    case BREATH -> {
                        if (bird.isSubmergedInWater()) continue;
                        sound = RiverSounds.HERON_BREATH;
                        volume = .032F;
                        pitch = SoundCadence.pitch(bird.getUuid(), bird.isBaby() ? 1.15F : 1F);
                    }
                    case FLAP -> {
                        sound = RiverSounds.HERON_FLAP;
                        boolean power = bird.getFishingPhase() == HeronEntity.TAKEOFF
                                || bird.getFishingPhase() == HeronEntity.LANDING;
                        volume = power ? .20F : .10F;
                        // Longest take is .55 s. At >=1.88 pitch it finishes within a six-tick stroke.
                        pitch = SoundCadence.pitch(bird.getUuid(), power ? 1.94F : 1F);
                    }
                    case STEP -> {
                        sound = RiverSounds.HERON_STEP;
                        volume = .09F;
                    }
                    case SWIM -> {
                        sound = RiverSounds.HERON_WADE;
                        volume = .075F;
                        pitch *= 1.15F;
                    }
                    case EAT -> {
                        boolean food = bird.isHoldingFish() || bird.getFishingPhase() == HeronEntity.FEEDING;
                        sound = food ? RiverSounds.HERON_EAT : RiverSounds.HERON_BILL;
                        volume = food ? .13F : .07F;
                    }
                    case NEST -> {
                        sound = RiverSounds.HERON_NEST;
                        volume = .14F;
                    }
                    case BILL -> {
                        sound = RiverSounds.HERON_BILL;
                        volume = .075F;
                        pitch *= 1.1F;
                    }
                    default -> {
                        continue;
                    }
                }
                RiverSounds.playWildlife(bird, sound, volume, pitch);
            }
    }

    public static void beaver(BeaverEntity animal, long mask) {
        if (mask == 0) return;
        for (var cue : CUES)
            if ((mask & cue.bit()) != 0) {
                SoundEvent sound;
                float volume, pitch = SoundCadence.pitch(animal.getUuid(), 1F);
                switch (cue) {
                    case RUSTLE -> {
                        sound = RiverSounds.BEAVER_RUSTLE;
                        volume = animal.isMealSleeping() ? .05F : .085F;
                    }
                    case BREATH -> {
                        if (animal.breathingWouldOverlapSnore() || animal.isSubmergedInWater()) continue;
                        sound = RiverSounds.BEAVER_BREATH;
                        volume = .035F;
                        pitch *= .85F;
                    }
                    case STEP -> {
                        sound = RiverSounds.BEAVER_STEP;
                        volume = .11F;
                        pitch *= .9F;
                    }
                    case SWIM -> {
                        sound = RiverSounds.BEAVER_SWIM;
                        volume = .075F;
                    }
                    case GNAW -> {
                        sound = RiverSounds.BEAVER_GNAW;
                        volume = .28F;
                    }
                    case EAT -> {
                        sound = RiverSounds.BEAVER_EAT;
                        volume = .25F;
                    }
                    case DIG -> {
                        sound = RiverSounds.BEAVER_DIG;
                        volume = .15F;
                        pitch *= .9F;
                    }
                    case TIMBER -> {
                        sound = RiverSounds.BEAVER_TIMBER;
                        volume = animal.draggingTimber() ? .16F : .085F;
                        pitch *= .85F;
                    }
                    case TAIL_SLAP -> {
                        sound = animal.isTouchingWater() ? RiverSounds.BEAVER_TAIL_SLAP : RiverSounds.BEAVER_DIG;
                        volume = animal.isTouchingWater() ? .55F : .24F;
                        pitch *= .85F;
                    }
                    default -> {
                        continue;
                    }
                }
                RiverSounds.playWildlife(animal, sound, volume, pitch);
            }
    }

    public static void vole(WaterVoleEntity animal, long mask) {
        if (mask == 0) return;
        for (var cue : CUES)
            if ((mask & cue.bit()) != 0) {
                SoundEvent sound;
                float volume, pitch = SoundCadence.pitch(animal.getUuid(), 1.25F);
                switch (cue) {
                    case RUSTLE -> {
                        sound = RiverSounds.VOLE_RUSTLE;
                        volume = .055F;
                    }
                    case BREATH -> {
                        if (animal.isSubmergedInWater()) continue;
                        sound = RiverSounds.VOLE_BREATH;
                        volume = animal.activity() == WaterVoleEntity.HIDING ? .018F : .028F;
                        pitch = SoundCadence.pitch(animal.getUuid(), 1F);
                    }
                    case STEP -> {
                        sound = RiverSounds.VOLE_STEP;
                        volume = .055F;
                    }
                    case SWIM -> {
                        sound = RiverSounds.VOLE_SWIM;
                        volume = .045F;
                    }
                    case NIBBLE -> {
                        sound = RiverSounds.VOLE_NIBBLE;
                        volume = .15F;
                        pitch = SoundCadence.pitch(animal.getUuid(), 1.1F);
                    }
                    default -> {
                        continue;
                    }
                }
                RiverSounds.playWildlife(animal, sound, volume, pitch);
            }
    }
}
