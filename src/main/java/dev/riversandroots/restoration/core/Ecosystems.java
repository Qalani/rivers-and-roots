package dev.riversandroots.restoration.core;

import dev.riversandroots.restoration.river.RiverEcosystem;
import dev.riversandroots.restoration.woodland.WoodlandEcosystem;
import java.util.List;
import java.util.Optional;

/** The registered ecosystems, in a fixed order with rivers first. */
public final class Ecosystems {
    public static final String RIVER = "river", WOODLAND = "woodland";

    private Ecosystems() {}

    private static final class Registry {
        static final List<Ecosystem> ALL = List.of(RiverEcosystem.INSTANCE, WoodlandEcosystem.INSTANCE);
    }

    public static List<Ecosystem> all() {
        return Registry.ALL;
    }

    public static Ecosystem river() {
        return RiverEcosystem.INSTANCE;
    }

    public static Ecosystem woodland() {
        return WoodlandEcosystem.INSTANCE;
    }

    public static Optional<Ecosystem> get(String id) {
        for (var ecosystem : Registry.ALL) if (ecosystem.id().equals(id)) return Optional.of(ecosystem);
        return Optional.empty();
    }

    /** Finds a task kind by its saved name (a bare river name or a qualified name) in any ecosystem. */
    public static Optional<TaskKind> taskKind(String name) {
        for (var ecosystem : Registry.ALL) {
            var kind = ecosystem.taskKind(name);
            if (kind.isPresent()) return kind;
        }
        return Optional.empty();
    }
}
