package dev.riversandroots.sound;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.fishery.FisheryDockhandEntity;
import dev.riversandroots.fishery.FisheryEntities;
import dev.riversandroots.fishery.FisherySkiffEntity;
import dev.riversandroots.vole.WaterVoleContent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvent;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Real server dispatch/registry checks. These do not claim to evaluate what a human hears. */
public final class RiverSoundsGameTests implements FabricGameTest {
    private record Probe(LivingEntity entity, SoundEvent sound, int group) {}

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "river_audio_registry")
    public void everyDeclaredSoundHasItsOwnRegisteredModIdentity(TestContext test) {
        HashSet<Identifier> ids = new HashSet<>();
        HashSet<SoundEvent> events = new HashSet<>();
        int count = 0;
        for (Field field : RiverSounds.class.getFields())
            if (field.getType() == SoundEvent.class) {
                try {
                    SoundEvent event = (SoundEvent) field.get(null);
                    Identifier id = Registries.SOUND_EVENT.getId(event);
                    test.assertTrue(
                            id != null && id.getNamespace().equals(RiversAndRoots.MOD_ID),
                            field.getName()
                                    + " is available in the live Minecraft sound registry under this mod's namespace");
                    test.assertTrue(
                            Registries.SOUND_EVENT.get(id) == event && ids.add(id) && events.add(event),
                            field.getName() + " has a distinct registered event instead of aliasing another behaviour");
                    count++;
                } catch (IllegalAccessException e) {
                    throw new AssertionError("Public sound constant was inaccessible", e);
                }
            }
        test.assertTrue(
                count == 53 && ids.size() == 53,
                "All 53 wildlife, crew and hull events registered before registry freeze");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "river_audio_dispatch_gates")
    public void livingSilentDeadAndIndependentlyMutedEntitiesUseTheActualServerDispatchGates(TestContext test) {
        double[] volumes = volumes();
        List<Probe> actors = actors(test);
        try {
            allVolumes(1);
            for (Probe probe : actors)
                test.assertTrue(play(probe, .2F, 1), "A living server entity can dispatch its short sound");
            for (int muted = 0; muted < 3; muted++) {
                allVolumes(1);
                volume(muted, 0);
                for (Probe probe : actors)
                    test.assertTrue(
                            play(probe, .2F, 1) == (probe.group() != muted),
                            "Muting one group suppresses only that group, leaving the other two useful controls independent");
            }
            allVolumes(1);
            for (Probe probe : actors) {
                probe.entity().setSilent(true);
                test.assertFalse(play(probe, .2F, 1), "Vanilla Silent NBT suppresses all new sounds");
                probe.entity().setSilent(false);
                test.assertFalse(
                        play(probe, 0, 1)
                                || play(probe, Float.NaN, 1)
                                || play(probe, Float.POSITIVE_INFINITY, 1)
                                || play(probe, .2F, Float.NaN),
                        "Empty/non-finite audio parameters never reach Minecraft's sound broadcaster");
                probe.entity().setHealth(0);
                test.assertFalse(play(probe, .2F, 1), "Dead entities cannot continue ambient or activity sounds");
            }
            test.complete();
        } finally {
            restoreVolumes(volumes);
            actors.forEach(probe -> probe.entity().discard());
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "river_audio_gameplay_integrity")
    public void soundDispatchCannotMoveAnimalsChangeTheirAiOrTransferRealCargo(TestContext test) {
        double[] volumes = volumes();
        List<Probe> actors = actors(test);
        try {
            allVolumes(1);
            for (Probe probe : actors) {
                LivingEntity animal = probe.entity();
                animal.setVelocity(new Vec3d(.015, .025, -.035));
                animal.setNoGravity(true);
                if (animal instanceof FisherySkiffEntity boat) {
                    ItemStack salmon = new ItemStack(Items.SALMON, 11);
                    salmon.set(DataComponentTypes.CUSTOM_NAME, Text.literal("A real catch, not an audio effect"));
                    boat.setStack(0, salmon);
                    boat.setStack(1, new ItemStack(Items.COD, 7));
                }
                if (animal instanceof FisheryDockhandEntity worker) {
                    NbtCompound state = new NbtCompound();
                    worker.writeCustomDataToNbt(state);
                    state.put(
                            "CarriedCatch",
                            new ItemStack(Items.COD, 5).encode(test.getWorld().getRegistryManager()));
                    worker.readCustomDataFromNbt(state);
                }
                // Full entity NBT includes UUID, transforms, flags, health, AI phase and any real cargo/crew identity.
                NbtCompound before = animal.writeNbt(new NbtCompound());
                for (int attempt = 0; attempt < 20; attempt++)
                    test.assertTrue(
                            play(probe, .15F, .9F + attempt * .01F),
                            "The real server dispatch accepts finite short sound requests");
                NbtCompound after = animal.writeNbt(new NbtCompound());
                test.assertTrue(
                        before.equals(after),
                        "Dispatch leaves all persisted movement, health, AI, inventory and worker identity unchanged for "
                                + animal.getType());
            }
            test.complete();
        } finally {
            restoreVolumes(volumes);
            actors.forEach(probe -> probe.entity().discard());
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "river_audio_native_death")
    public void nativeDeathVoicesKeepTheirTimingWithoutAllowingDeadAmbientLoops(TestContext test) {
        var heron = ModEntities.HERON.create(test.getWorld());
        heron.refreshPositionAndAngles(test.getAbsolutePos(new BlockPos(4, 3, 4)), 0, 0);
        try {
            heron.setHealth(0);
            test.assertTrue(
                    RiverSounds.playNativeVoice(heron, RiverSounds.HERON_DEATH, .15F, .95F),
                    "Minecraft may play the native death hook after health reaches zero");
            test.assertFalse(
                    RiverSounds.playWildlife(heron, RiverSounds.HERON_RUSTLE, .15F, 1),
                    "Death eligibility must not reopen ordinary animation sounds");
            test.assertFalse(
                    RiverSounds.playNativeVoice(heron, RiverSounds.HERON_RUSTLE, .15F, 1),
                    "Only explicitly registered injury/death voices use this narrow hook");
            test.assertFalse(
                    RiverSounds.playNativeVoice(heron, RiverSounds.HERON_DEATH, 0, 1),
                    "An already scaled mute is retained without a second volume multiplier");
            heron.setSilent(true);
            test.assertFalse(
                    RiverSounds.playNativeVoice(heron, RiverSounds.HERON_DEATH, .15F, 1),
                    "Silent NBT also silences native death voices");
            heron.setSilent(false);
            heron.discard();
            test.assertFalse(
                    RiverSounds.playNativeVoice(heron, RiverSounds.HERON_DEATH, .15F, 1),
                    "Removed entities cannot replay a death voice");
            test.complete();
        } finally {
            heron.discard();
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "river_audio_unloaded_chunks")
    public void distantAudioDispatchNeverRequestsTheUnloadedTerrainAtItsPosition(TestContext test) {
        double[] volumes = volumes();
        var heron = ModEntities.HERON.create(test.getWorld());
        BlockPos distant = new BlockPos(24000001, 80, 24000001);
        try {
            allVolumes(1);
            // An actual entity object can be queued for loading without its surrounding terrain being present yet.
            heron.refreshPositionAndAngles(distant.getX() + .5, distant.getY(), distant.getZ() + .5, 0, 0);
            test.assertTrue(
                    test.getWorld().getChunkManager().getWorldChunk(distant.getX() >> 4, distant.getZ() >> 4) == null,
                    "The fixture begins outside every loaded test region");
            test.assertTrue(
                    RiverSounds.playWildlife(heron, RiverSounds.HERON_CALL, .2F, 1),
                    "A positional sound can be dispatched without reading blocks at its source");
            test.assertTrue(
                    test.getWorld().getChunkManager().getWorldChunk(distant.getX() >> 4, distant.getZ() >> 4) == null,
                    "Sound dispatch did not synchronously create or load its distant source chunk");
            test.complete();
        } finally {
            restoreVolumes(volumes);
            heron.discard();
        }
    }

    private static List<Probe> actors(TestContext test) {
        var world = test.getWorld();
        List<Probe> result = new ArrayList<>(List.of(
                new Probe(ModEntities.HERON.create(world), RiverSounds.HERON_CALL, 0),
                new Probe(BeaverContent.BEAVER.create(world), RiverSounds.BEAVER_CHATTER, 0),
                new Probe(WaterVoleContent.WATER_VOLE.create(world), RiverSounds.VOLE_SQUEAK, 0),
                new Probe(FisheryEntities.DOCKHAND.create(world), RiverSounds.CREW_GREETING, 1),
                new Probe(FisheryEntities.SKIFF.create(world), RiverSounds.SKIFF_PADDLE, 2)));
        for (int n = 0; n < result.size(); n++) {
            var animal = result.get(n).entity();
            var pos = test.getAbsolutePos(new BlockPos(10 + n * 2, 3, 12));
            animal.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 21, 0);
            test.assertTrue(world.spawnEntity(animal), "A real registered mob is present in the ServerWorld fixture");
        }
        return result;
    }

    private static boolean play(Probe probe, float volume, float pitch) {
        return switch (probe.group()) {
            case 0 -> RiverSounds.playWildlife(probe.entity(), probe.sound(), volume, pitch);
            case 1 -> RiverSounds.playCrew(probe.entity(), probe.sound(), volume, pitch);
            default -> RiverSounds.playSkiff(probe.entity(), probe.sound(), volume, pitch);
        };
    }

    private static double[] volumes() {
        return new double[] {
            RiversAndRoots.CONFIG.wildlifeSoundVolume,
            RiversAndRoots.CONFIG.fisheryCrewSoundVolume,
            RiversAndRoots.CONFIG.fisherySkiffSoundVolume
        };
    }

    private static void restoreVolumes(double[] values) {
        for (int n = 0; n < 3; n++) volume(n, values[n]);
    }

    private static void allVolumes(double value) {
        for (int n = 0; n < 3; n++) volume(n, value);
    }

    private static void volume(int group, double value) {
        switch (group) {
            case 0 -> RiversAndRoots.CONFIG.wildlifeSoundVolume = value;
            case 1 -> RiversAndRoots.CONFIG.fisheryCrewSoundVolume = value;
            default -> RiversAndRoots.CONFIG.fisherySkiffSoundVolume = value;
        }
    }
}
