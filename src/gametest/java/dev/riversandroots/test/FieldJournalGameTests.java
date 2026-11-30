package dev.riversandroots.test;

import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RestorationPolicy;
import dev.riversandroots.network.HabitatVisualPayload;
import dev.riversandroots.network.JournalPayload;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

public final class FieldJournalGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void discoveriesProjectsAndClaimedSitesSurviveASave(TestContext context) throws Exception {
        FieldJournalState state = new FieldJournalState();
        UUID user = UUID.randomUUID();
        var notes = state.notes(user);
        notes.discoveries.addAll(List.of("heron", "marsh_iris", "heron_chick"));
        notes.completedSites.add("minecraft:overworld:" + ChunkPos.toLong(-20, 9));
        notes.restorationRewards.put("minecraft:overworld:" + ChunkPos.toLong(-20, 9), 15);
        notes.restorationMarks = 67;
        notes.restorationMarksEarned = 112;
        notes.restorationCreditRemainder = 17;
        String patchKey = "minecraft:overworld:" + ChunkPos.toLong(-20, 9);
        notes.rewardPatches.put(patchKey, new FieldJournalState.RewardPatch(23, new long[] {15, 0, 0, 0}, 188));
        notes.rewardPatches.get(patchKey).completed = true;
        notes.history.add(
                new FieldJournalState.Survey("minecraft:overworld", -20, 9, "THRIVING", .86, 100, 75, 90, 0, 1000));
        notes.project = new FieldJournalState.Project("minecraft:overworld", ChunkPos.toLong(5, -8), 100, .2);
        notes.project.progress = new RestorationPolicy.Progress(true, false, 1400, 2000);
        var lookup = context.getWorld().getRegistryManager();
        NbtCompound nbt = state.writeNbt(new NbtCompound(), lookup);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(nbt, bytes);
        var restored = FieldJournalState.readNbt(
                        NbtIo.readCompressed(
                                new ByteArrayInputStream(bytes.toByteArray()), NbtSizeTracker.ofUnlimitedBytes()),
                        lookup)
                .existing(user);
        context.assertTrue(
                restored != null && restored.discoveries.equals(notes.discoveries),
                "Discovered wildlife and plants survive saving");
        context.assertTrue(
                restored.completedSites.equals(notes.completedSites),
                "Claimed restoration sites must survive saving to prevent repeat rewards");
        context.assertTrue(
                restored.restorationRewards.equals(notes.restorationRewards),
                "Functional reward tiers survive saving independently of legacy plaques");
        context.assertTrue(
                restored.restorationMarks == 67
                        && restored.restorationMarksEarned == 112
                        && restored.restorationCreditRemainder == 17,
                "Marks and fractional earned credit survive saving");
        var patch = restored.rewardPatches.get(patchKey);
        context.assertTrue(
                patch != null
                        && patch.baselineQuality == 23
                        && patch.waterColumns() == 4
                        && patch.creditedUnits == 188
                        && patch.completed,
                "Immutable patch evidence, completion and paid high-water marks survive saving");
        context.assertTrue(
                restored.history.equals(notes.history),
                "Survey history survives with its original coordinates and metrics");
        context.assertTrue(
                restored.project != null
                        && restored.project.chunk == notes.project.chunk
                        && restored.project.progress.equals(notes.project.progress),
                "Active project and hold progress survive saving");
        nbt.putInt("Schema", 99);
        context.assertTrue(
                FieldJournalState.readNbt(nbt, lookup).existing(user) == null, "Unknown journal schema is not guessed");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void journalAndHabitatPacketsRoundTripWithoutClientClasses(TestContext context) {
        RegistryByteBuf buffer =
                new RegistryByteBuf(Unpooled.buffer(), context.getWorld().getRegistryManager());
        try {
            JournalPayload journal = new JournalPayload(
                    "Field Journal", List.of("Heron\nA nearby nest.", "River survey\nThriving: 86/100"));
            JournalPayload.CODEC.encode(buffer, journal);
            context.assertTrue(
                    JournalPayload.CODEC.decode(buffer).equals(journal),
                    "Field journal pages must reach the client intact");
            buffer.clear();
            HabitatVisualPayload habitat = new HabitatVisualPayload(new BlockPos(-42, 63, 120), 1, .86F);
            HabitatVisualPayload.CODEC.encode(buffer, habitat);
            context.assertTrue(
                    HabitatVisualPayload.CODEC.decode(buffer).equals(habitat),
                    "Habitat appearance must use the server's assessed state and water position");
            context.assertTrue(
                    new HabitatVisualPayload(BlockPos.ORIGIN, 255, Float.NaN).state() == 3,
                    "Invalid visual state safely clears effects");
        } finally {
            buffer.release();
        }
        context.complete();
    }
}
