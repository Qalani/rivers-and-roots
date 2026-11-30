package dev.riversandroots.fishery;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;

/** Exercise all new crew audio timelines on actual server actors without executing their jobs. */
public final class FisheryAnimationAudioGameTests implements FabricGameTest {
    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_animation_audio_integrity")
    public void everyGestureAndJobSoundKeepsActualCargoPoseIdentityAndBehaviourRandomnessUntouched(TestContext test) {
        var boat = FisheryEntities.SKIFF.create(test.getWorld());
        var worker = FisheryEntities.DOCKHAND.create(test.getWorld());
        List<LivingEntity> actors = List.of(boat, worker);
        try {
            for (int index = 0; index < actors.size(); index++) {
                LivingEntity actor = actors.get(index);
                BlockPos at = test.getAbsolutePos(new BlockPos(10 + index * 2, 3, 12));
                actor.refreshPositionAndAngles(at.getX() + .5, at.getY(), at.getZ() + .5, 29, 0);
                test.assertTrue(
                        test.getWorld().spawnEntity(actor),
                        "The audio actor is a real registered entity in the server world");
            }
            boat.setStack(0, new ItemStack(Items.SALMON, 11));
            boat.setStack(1, new ItemStack(Items.COD, 7));
            NbtCompound workerCargo = new NbtCompound();
            worker.writeCustomDataToNbt(workerCargo);
            workerCargo.put(
                    "CarriedCatch",
                    new ItemStack(Items.COD, 5).encode(test.getWorld().getRegistryManager()));
            worker.readCustomDataFromNbt(workerCargo);
            for (LivingEntity actor : actors) {
                FisheryCrewAudio audio = actor instanceof FisherySkiffEntity skiff
                        ? skiff.socialState().audio()
                        : ((FisheryDockhandEntity) actor).socialState().audio();
                NbtCompound before = actor.writeNbt(new NbtCompound());
                long seed = actor.getUuid().getLeastSignificantBits() ^ 0x1240A0D10L;
                actor.getRandom().setSeed(seed);
                long expected = Random.create(seed).nextLong();
                for (int type = FisherySocialState.WAVE; type <= FisherySocialState.SHOW_CATCH; type++)
                    for (int role = 0; role < 2; role++)
                        for (int variant = 0; variant < 4; variant++) {
                            audio.beginSocial();
                            for (int tick = 0; tick <= FisherySocialState.duration(type, variant); tick++) {
                                audio.tick();
                                audio.social(type, role, variant, tick);
                            }
                        }
                for (int variant = 0; variant < 4; variant++) {
                    audio.beginSocial();
                    for (int tick = 0; tick < 68 + variant * 4; tick++) {
                        audio.tick();
                        audio.collision(tick, variant);
                    }
                    for (int role = 0; role < 2; role++) {
                        audio.beginSocial();
                        for (int tick = 0; tick <= FisherySocialState.HANDOFF_DURATION; tick++) {
                            audio.tick();
                            audio.handover(role, variant, tick, tick >= FisherySocialState.HANDOFF_CONTACT_TICK);
                        }
                    }
                }
                audio.footstep(.028 * .028);
                audio.unloading(4);
                audio.delivered(5);
                test.assertTrue(
                        actor.getRandom().nextLong() == expected,
                        "Every voice/material cue uses independent variation and leaves behaviour randomness untouched");
                test.assertTrue(
                        before.equals(actor.writeNbt(new NbtCompound())),
                        "Animation audio cannot move an actor, alter crew identity or transfer any real fish");
            }
            test.assertTrue(
                    boat.getStack(0).getCount() == 11
                            && boat.getStack(1).getCount() == 7
                            && worker.carriedStack().getCount() == 5,
                    "Played offering, contact, recovery and delivery sounds never synthesize an inventory action");
            test.complete();
        } finally {
            actors.forEach(LivingEntity::discard);
        }
    }
}
