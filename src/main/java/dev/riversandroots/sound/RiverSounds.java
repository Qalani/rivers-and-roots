package dev.riversandroots.sound;

import dev.riversandroots.RiversAndRoots;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;

/** Short spatial recordings. Scheduling stays with each behaviour; no audio world scans or loops. */
public final class RiverSounds {
    public static final SoundEvent HERON_CALL = register("entity.heron.ambient");
    public static final SoundEvent HERON_HURT = register("entity.heron.hurt");
    public static final SoundEvent HERON_DEATH = register("entity.heron.death");
    public static final SoundEvent HERON_FLAP = register("entity.heron.flap");
    public static final SoundEvent HERON_SPLASH = register("entity.heron.fish_strike");
    public static final SoundEvent EAGLE_CALL = register("entity.white_tailed_eagle.ambient");
    public static final SoundEvent EAGLE_HURT = register("entity.white_tailed_eagle.hurt");
    public static final SoundEvent EAGLE_FLAP = register("entity.white_tailed_eagle.flap");
    public static final SoundEvent EAGLE_STRIKE = register("entity.white_tailed_eagle.strike");
    public static final SoundEvent EAGLE_FEED = register("entity.white_tailed_eagle.feed");
    public static final SoundEvent BEAVER_CHATTER = register("entity.beaver.ambient");
    public static final SoundEvent BEAVER_HURT = register("entity.beaver.hurt");
    public static final SoundEvent BEAVER_DEATH = register("entity.beaver.death");
    public static final SoundEvent BEAVER_GNAW = register("entity.beaver.gnaw");
    public static final SoundEvent BEAVER_EAT = register("entity.beaver.eat");
    public static final SoundEvent BEAVER_SNORE = register("entity.beaver.snore");
    public static final SoundEvent BEAVER_TAIL_SLAP = register("entity.beaver.tail_slap");
    public static final SoundEvent VOLE_SQUEAK = register("entity.water_vole.ambient");
    public static final SoundEvent VOLE_HURT = register("entity.water_vole.hurt");
    public static final SoundEvent VOLE_DEATH = register("entity.water_vole.death");
    public static final SoundEvent VOLE_NIBBLE = register("entity.water_vole.nibble");
    public static final SoundEvent CREW_GREETING = register("entity.fishery_crew.greeting");
    public static final SoundEvent CREW_CHAT = register("entity.fishery_crew.chat");
    public static final SoundEvent CREW_CHEER = register("entity.fishery_crew.cheer");
    public static final SoundEvent CREW_GRUMBLE = register("entity.fishery_crew.grumble");
    public static final SoundEvent CREW_SURPRISED = register("entity.fishery_crew.surprised");
    public static final SoundEvent CREW_HANDOVER = register("entity.fishery_crew.handover");
    public static final SoundEvent CREW_HURT = register("entity.fishery_crew.hurt");
    public static final SoundEvent SKIFF_PADDLE = register("entity.fishery_skiff.paddle");
    public static final SoundEvent SKIFF_CREAK = register("entity.fishery_skiff.creak");
    public static final SoundEvent SKIFF_BUMP = register("entity.fishery_skiff.bump");
    public static final SoundEvent SKIFF_MOOR = register("entity.fishery_skiff.moor");

    // Event aliases reuse the player's installed Minecraft resources with our own subtitles.
    public static final SoundEvent HERON_RUSTLE = register("entity.heron.rustle");
    public static final SoundEvent HERON_STEP = register("entity.heron.step");
    public static final SoundEvent HERON_WADE = register("entity.heron.wade");
    public static final SoundEvent HERON_BREATH = register("entity.heron.breathe");
    public static final SoundEvent HERON_EAT = register("entity.heron.eat");
    public static final SoundEvent HERON_NEST = register("entity.heron.nest");
    public static final SoundEvent HERON_BILL = register("entity.heron.bill_wipe");
    public static final SoundEvent BEAVER_RUSTLE = register("entity.beaver.rustle");
    public static final SoundEvent BEAVER_BREATH = register("entity.beaver.breathe");
    public static final SoundEvent BEAVER_DIG = register("entity.beaver.dig");
    public static final SoundEvent BEAVER_STEP = register("entity.beaver.step");
    public static final SoundEvent BEAVER_SWIM = register("entity.beaver.swim");
    public static final SoundEvent BEAVER_TIMBER = register("entity.beaver.timber");
    public static final SoundEvent VOLE_RUSTLE = register("entity.water_vole.rustle");
    public static final SoundEvent VOLE_STEP = register("entity.water_vole.step");
    public static final SoundEvent VOLE_SWIM = register("entity.water_vole.swim");
    public static final SoundEvent VOLE_BREATH = register("entity.water_vole.breathe");
    public static final SoundEvent CREW_GESTURE = register("entity.fishery_crew.gesture");
    public static final SoundEvent CREW_STEP = register("entity.fishery_crew.step");
    public static final SoundEvent CREW_CARGO = register("entity.fishery_crew.cargo");
    public static final SoundEvent CREW_EFFORT = register("entity.fishery_crew.effort");
    public static final SoundEvent CREW_WHISTLE = register("entity.fishery_crew.whistle");
    public static final SoundEvent SKIFF_CAST = register("entity.fishery_skiff.cast");
    public static final SoundEvent SKIFF_REEL = register("entity.fishery_skiff.reel");
    public static final SoundEvent SKIFF_FLOAT = register("entity.fishery_skiff.float");
    public static final SoundEvent SKIFF_UNMOOR = register("entity.fishery_skiff.unmoor");
    public static final SoundEvent SKIFF_PENNANT = register("entity.fishery_skiff.pennant");

    private RiverSounds() {}

    public static void register() {
        /* Loading this class registers all events before registry freeze. */
    }

    private static SoundEvent register(String name) {
        var id = RiversAndRoots.id(name);
        return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
    }

    public static float wildlifeVolume() {
        return multiplier(RiversAndRoots.CONFIG == null ? 1 : RiversAndRoots.CONFIG.wildlifeSoundVolume);
    }

    public static float crewVolume() {
        return multiplier(RiversAndRoots.CONFIG == null ? 1 : RiversAndRoots.CONFIG.fisheryCrewSoundVolume);
    }

    public static float skiffVolume() {
        return multiplier(RiversAndRoots.CONFIG == null ? 1 : RiversAndRoots.CONFIG.fisherySkiffSoundVolume);
    }

    private static float multiplier(double value) {
        return Double.isFinite(value) ? (float) Math.clamp(value, 0, 2) : 0;
    }

    public static boolean playWildlife(Entity entity, SoundEvent sound, float volume, float pitch) {
        return play(entity, sound, volume * wildlifeVolume(), pitch);
    }

    public static boolean playCrew(Entity entity, SoundEvent sound, float volume, float pitch) {
        return play(entity, sound, volume * crewVolume(), pitch);
    }

    public static boolean playSkiff(Entity entity, SoundEvent sound, float volume, float pitch) {
        return play(entity, sound, volume * skiffVolume(), pitch);
    }
    /** Called only for our voices from Minecraft's normal hurt/death hook; volume is already scaled. */
    public static boolean playNativeVoice(Entity entity, SoundEvent sound, float scaledVolume, float pitch) {
        if (sound != HERON_HURT
                && sound != HERON_DEATH
                && sound != BEAVER_HURT
                && sound != BEAVER_DEATH
                && sound != VOLE_HURT
                && sound != VOLE_DEATH
                && sound != CREW_HURT) return false;
        return dispatch(entity, sound, scaledVolume, pitch, true);
    }

    private static boolean play(Entity entity, SoundEvent sound, float volume, float pitch) {
        return dispatch(entity, sound, volume, pitch, false);
    }

    private static boolean dispatch(Entity entity, SoundEvent sound, float volume, float pitch, boolean deathVoice) {
        if (!(entity.getWorld() instanceof ServerWorld world)
                || entity.isSilent()
                || entity.isRemoved()
                || !deathVoice && !entity.isAlive()
                || !Float.isFinite(volume)
                || volume <= 0
                || !Float.isFinite(pitch)) return false;
        world.playSound(
                null,
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                sound,
                SoundCategory.NEUTRAL,
                Math.min(volume, 1),
                Math.clamp(pitch, .5F, 2F),
                SoundCadence.sampleSeed(
                        entity.getUuid(), world.getTime(), sound.getId().hashCode()));
        return true;
    }
}
