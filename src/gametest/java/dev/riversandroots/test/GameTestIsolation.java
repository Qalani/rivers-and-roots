package dev.riversandroots.test;

import dev.riversandroots.beaver.engineering.BeaverTestIsolation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resets world state shared between GameTest batches.
 *
 * <p>Vanilla runs batches one after another in a single world and lays every test out on one grid without clearing
 * it. Persistent animals and beaver colonies left by finished tests therefore sat within reach of later tests: a
 * beaver within 64 blocks of a leftover colony joins it, and once that colony starts building the beaver works
 * instead of doing what its own test expects. Those tests failed intermittently, depending on how far the leftover
 * colony's planning had progressed. Every test of the previous batch has finished when the next batch starts, so its
 * leftovers can be removed safely. {@code TestStructurePlacerMixin} also starts each batch on untouched ground.
 */
public final class GameTestIsolation {
    private static final Logger LOGGER = LoggerFactory.getLogger("riversandroots-test");

    private GameTestIsolation() {}

    public static void beforeBatch(ServerWorld world) {
        List<Entity> leftovers = new ArrayList<>();
        for (Entity entity : world.iterateEntities()) if (!(entity instanceof PlayerEntity)) leftovers.add(entity);
        leftovers.forEach(Entity::discard);
        int colonies = BeaverTestIsolation.forgetAllColonies(world);
        if (!leftovers.isEmpty() || colonies > 0)
            LOGGER.info(
                    "Cleared {} leftover entities and {} beaver colonies before the next batch",
                    leftovers.size(),
                    colonies);
    }
}
