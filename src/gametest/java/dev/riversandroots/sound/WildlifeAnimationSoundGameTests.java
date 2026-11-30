package dev.riversandroots.sound;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.vole.WaterVoleContent;
import dev.riversandroots.vole.WaterVoleEntity;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.sound.SoundEvent;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Executes the real species dispatch and native damage-sound hooks in a ServerWorld. */
public final class WildlifeAnimationSoundGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wildlife_animation_native_voice_rng")
    public void NativeInjuryDeathAndMutedVoiceHooksLeaveBothGameplayRandomStreamsUntouched(TestContext test) {
        MobEntity[] actors = {
            ModEntities.HERON.create(test.getWorld()),
            BeaverContent.BEAVER.create(test.getWorld()),
            WaterVoleContent.WATER_VOLE.create(test.getWorld())
        };
        SoundEvent[] hurt = {RiverSounds.HERON_HURT, RiverSounds.BEAVER_HURT, RiverSounds.VOLE_HURT};
        SoundEvent[] death = {RiverSounds.HERON_DEATH, RiverSounds.BEAVER_DEATH, RiverSounds.VOLE_DEATH};
        try {
            for (int i = 0; i < actors.length; i++) {
                var actor = actors[i];
                test.assertTrue(actor != null, "Registered wildlife entity is constructible");
                actor.setAiDisabled(true);
                actor.setPosition(Vec3d.ofCenter(test.getAbsolutePos(BlockPos.ORIGIN.up())));
                long worldSeed = 0x51A92400L + i, entitySeed = 0xAC710000L + i;
                test.getWorld().random.setSeed(worldSeed);
                actor.getRandom().setSeed(entitySeed);
                long expectedWorld = test.getWorld().random.nextLong(),
                        expectedEntity = actor.getRandom().nextLong();
                // Compare each installed RNG implementation with itself (including performance mods).
                test.getWorld().random.setSeed(worldSeed);
                actor.getRandom().setSeed(entitySeed);
                actor.playSound(hurt[i], .2F, actor.getSoundPitch());
                actor.playSound(hurt[i], 0, actor.getSoundPitch());
                actor.setSilent(true);
                actor.playSound(hurt[i], .2F, actor.getSoundPitch());
                actor.setSilent(false);
                actor.setHealth(0);
                NbtCompound before = actor.writeNbt(new NbtCompound());
                actor.playSound(death[i], .2F, actor.getSoundPitch());
                test.assertTrue(
                        before.equals(actor.writeNbt(new NbtCompound())),
                        "The real death sound does not revive, move or alter the dying animal");
                test.assertTrue(
                        test.getWorld().random.nextLong() == expectedWorld,
                        "Native voice packets do not consume the world's trip/ecology random stream");
                test.assertTrue(
                        actor.getRandom().nextLong() == expectedEntity,
                        "Stable voice pitch does not consume the animal's gameplay random stream");
            }
            test.complete();
        } finally {
            for (var actor : actors) if (actor != null) actor.discard();
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wildlife_animation_dispatch_without_terrain")
    public void EveryWildlifePosePalettePreservesRealStateAndDoesNotLoadTerrain(TestContext test) {
        var heron = ModEntities.HERON.create(test.getWorld());
        var beaver = BeaverContent.BEAVER.create(test.getWorld());
        var vole = WaterVoleContent.WATER_VOLE.create(test.getWorld());
        MobEntity[] actors = {heron, beaver, vole};
        BlockPos far = new BlockPos(24000001, 70, 24000001);
        try {
            test.assertTrue(
                    test.getWorld().getChunkManager().getWorldChunk(far.getX() >> 4, far.getZ() >> 4) == null,
                    "Fixture starts in absent terrain");
            for (var actor : actors) {
                actor.setPosition(Vec3d.ofCenter(far));
                actor.setVelocity(.015, .02, -.025);
                actor.setNoGravity(true);
                NbtCompound before = actor.writeNbt(new NbtCompound());
                if (actor instanceof HeronEntity bird)
                    for (int state = 0; state <= HeronEntity.BILL_WIPING; state++)
                        WildlifeSoundEffects.heron(
                                bird, WildlifeAnimationAudio.coverage(WildlifeAnimationAudio.Species.HERON, state));
                if (actor instanceof BeaverEntity animal)
                    for (int state = 0; state <= BeaverEntity.SLEEPING; state++)
                        WildlifeSoundEffects.beaver(
                                animal, WildlifeAnimationAudio.coverage(WildlifeAnimationAudio.Species.BEAVER, state));
                if (actor instanceof WaterVoleEntity animal)
                    for (int state = 0; state <= WaterVoleEntity.FLEEING; state++)
                        WildlifeSoundEffects.vole(
                                animal, WildlifeAnimationAudio.coverage(WildlifeAnimationAudio.Species.VOLE, state));
                test.assertTrue(
                        before.equals(actor.writeNbt(new NbtCompound())),
                        "Every pose palette leaves all serialized health, movement, habitat and inventory state unchanged");
            }
            test.assertTrue(
                    test.getWorld().getChunkManager().getWorldChunk(far.getX() >> 4, far.getZ() >> 4) == null,
                    "Animation sound palettes never request missing terrain");
            test.complete();
        } finally {
            for (var actor : actors) if (actor != null) actor.discard();
        }
    }
}
