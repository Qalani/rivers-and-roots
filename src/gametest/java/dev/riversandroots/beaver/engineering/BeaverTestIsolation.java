package dev.riversandroots.beaver.engineering;

import java.util.List;
import java.util.UUID;
import net.minecraft.server.world.ServerWorld;

/** Test-only access to beaver engineering state that must not leak from one GameTest batch into the next. */
public final class BeaverTestIsolation {
    private BeaverTestIsolation() {}

    /** Forgets every colony, so a later test's beavers cannot be recruited into an earlier test's settlement. */
    public static int forgetAllColonies(ServerWorld world) {
        List<UUID> ids = List.copyOf(BeaverEngineering.state(world).colonies.keySet());
        for (UUID id : ids) BeaverEngineering.discardColony(world, id);
        return ids.size();
    }
}
