package dev.riversandroots.restoration.core;

import dev.riversandroots.restoration.RestorationTier;
import java.util.List;
import java.util.Optional;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;

/**
 * One restorable ecosystem. The shared core (ledger, credit arithmetic, survey table, task tracking and the reward
 * shop) works only through this interface, so a new ecosystem needs no change there.
 *
 * <p>An ecosystem's methods receive the shared section, plan and goal types and may assume they are its own: the core
 * never passes one ecosystem's evidence to another.
 */
public interface Ecosystem {
    /** Stable, lower-case ID used in saves, such as {@code river}. */
    String id();

    String title();

    HabitatScorer scorer();

    TaskPlanner planner();

    CreditPolicy credit();

    SurveyStyle style();

    TierSpec tier(RestorationTier size);

    RestorationTier.Eligibility eligibility(RestorationTier size, HabitatSection section);

    /** Every task kind this ecosystem can plan, in a fixed order. */
    List<TaskKind> taskKinds();

    default Optional<TaskKind> taskKind(String name) {
        for (var kind : taskKinds()) if (kind.named(name)) return Optional.of(kind);
        return Optional.empty();
    }

    /** A full table survey; {@code previous} supplies retained observations and the original anchor. */
    HabitatScanner newSurvey(
            ServerWorld world,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            @Nullable HabitatSection previous);

    /**
     * Registers an uplift patch the first time a complete survey measures this chunk, or returns {@code null} when
     * the chunk cannot register yet (for example, when it no longer covers its generated habitat).
     *
     * @param cells this chunk's measured columns, minus any already registered by another ecosystem
     */
    @Nullable
    PatchRegistration register(
            ServerWorld world, HabitatSection section, ChunkPos chunk, List<? extends HabitatColumn> cells);

    /** Quality of a registered patch from its still-measured registered columns and this chunk's context only. */
    int patchQuality(HabitatSection section, ChunkPos chunk, List<? extends HabitatColumn> registered);

    FieldOverlay newFieldOverlay();

    /** Records the generated baseline while a new chunk is generated, from that chunk's evidence only. */
    void captureGeneratedBaseline(ServerWorld world, Chunk chunk);

    /** Celebrates a finished plan, after its Marks are paid. */
    void projectCompleted(ServerPlayerEntity player, boolean marksAwarded);

    /** The patch baseline and its fixed columns. */
    record PatchRegistration(int baseline, List<? extends HabitatColumn> columns) {}
}
