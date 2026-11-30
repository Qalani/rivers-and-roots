package dev.riversandroots.journal;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.nesting.Nesting;
import dev.riversandroots.network.RiverNetworking;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.watershed.HabitatSnapshot;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedState;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.IntProperty;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;

/** Persistent field observations and cached habitat visual updates; survey tables own restoration. */
public final class RiverJournal {
    private static final String SAVE_KEY = "riversandroots_field_journals";
    private static final Map<ServerWorld, Runtime> WORLDS = new IdentityHashMap<>();
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        entry(
                "heron",
                "The heron",
                "Watch quietly from the bank. Herons wade, scan for fish, groom and sometimes fly to another stretch. Sneaking lets you approach more closely.");
        entry(
                "heron_chick",
                "A new generation",
                "Chicks remain near their home and grow over time. Parents carry fish back to feed them. Keep a safe bank and open water near the nest.");
        entry(
                "heron_nest",
                "Heron nests",
                "Place a woven nest on a safe bank near water, then feed two adult herons raw fish. Thriving waterways can also encourage natural nesting.");
        entry(
                "heron_eggs",
                "Eggs and incubation",
                "Eggs develop in stages and hatch while the nest is loaded and cared for. A nest's appearance shows its eggs and hatching progress.");
        entry(
                "reed_bed",
                "Reed beds",
                "Reeds slow creatures and block boats. Plant them along the margins, leaving an open channel and a clear pool for fishing.");
        entry(
                "rushes",
                "Rushes",
                "Low wetland plants for shallow water and moist banks. They contribute vegetation to a river survey; bone meal helps establish more plants.");
        entry(
                "marsh_iris",
                "Marsh iris",
                "Flowering wetland vegetation brightens a healthy bank. Like rushes, it needs water contact and a suitable planting surface.");
        entry(
                "thriving",
                "Thriving water",
                "Open water, planted banks and few constructed barriers make a thriving habitat. Wildlife activity and gentle insect-like motes help reveal its condition.");
        entry(
                "normal",
                "A mixed habitat",
                "Normal waterways have room for improvement. A survey explains whether more vegetation, clearer channels or fewer barriers would help.");
        entry(
                "sparse",
                "Sparse water",
                "A bare or enclosed stretch supports less activity. Subtle murky and algal flecks indicate a habitat that could benefit from restoration.");
        entry(
                "flight",
                "A heron in flight",
                "Herons can lift off, glide along their waterway and land in another safe patch. Sudden approaches and injuries can startle them.");
        entry(
                "fishing",
                "The patient fisher",
                "A successful display leaves a fish briefly visible in the beak before it is swallowed or carried to a nest. These displays do not deplete the fish population.");
        entry(
                "water_vole",
                "Life in the covered bank",
                "Water voles explore freshwater banks, pause to peek through vegetation and make short swims. Join at least four distinct vegetation blocks along a connected bank beside water with grasses, rushes, reeds or planted habitat baskets. Existing planted-margin restoration can create these corridors. Leave open routes between cover and water.");
        entry(
                "vole_foraging",
                "A little riverside picnic",
                "Watch a water vole carry a blade of grass, settle upright and nibble with its front paws. They forage around nearby cover, then return to sheltered bank patches. Approach quietly to avoid startling them.");
        entry(
                "water_vole_burrow",
                "A home in the bank",
                "A Water Vole Burrow is a small bank shelter with an open entrance. Craft one and place it on a supported, vegetated freshwater bank. Keep its entrance dry and accessible. Voles can also shelter in vegetation; a burrow alone does not replace a connected living bank.");
        entry(
                "river_crews",
                "Meet the river crew",
                "Craft a River Crew member and a Fishing Skiff separately. Place the skiff in water, then use the crew member on its empty seat. Use another crew member on a fishery or Delivery Landing to hire its dockhand. Each worker keeps a nickname, outfit and personality: shy greeters, show-offs, grumblers and storytellers all have their own habits. A fishery adopts crewed skiffs waiting at its empty berths; fishing catches enter the boat's real cargo while it fishes.");
        entry(
                "river_deliveries",
                "Working river deliveries",
                "Place a Transport Hub near the river and two Delivery Landings along connected water. Open the hub's overhead chart, choose a source and destination, and link their route. Craft a Transport Skiff, place it beside the source and add a River Crew member; give each landing its own crew member too. Assign the skiff in the hub's Fleet view and choose a hotbar sample as the cargo filter. Workers physically load and receive real cargo. Fit Speed and Capacity modules I–IV into the skiff's two side slots. A turreted range tower above the landing extends routes; a rear cargo store and crane improve storage and handling. Up to four side docks add berths for supplied boats. Hoppers connect your storage. Blocked water, unloaded destinations and full inventories pause work with cargo kept safe.");
    }

    private static void entry(String id, String title, String body) {
        ENTRIES.put(id, new Entry(title, body));
    }

    private record Entry(String title, String body) {}

    private static final class Runtime {
        int cursor;
        final Map<UUID, Long> lastPoll = new LinkedHashMap<>();
    }

    private RiverJournal() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(RiverJournal::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> WORLDS.remove(world));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORLDS.clear());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> resetObservation(handler.player));
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register(
                (player, origin, destination) -> resetObservation(player));
    }

    public static FieldJournalState state(ServerWorld world) {
        return world.getServer()
                .getOverworld()
                .getPersistentStateManager()
                .getOrCreate(FieldJournalState.TYPE, SAVE_KEY);
    }

    private static void tick(ServerWorld world) {
        List<ServerPlayerEntity> players = world.getPlayers();
        if (players.isEmpty()) {
            WORLDS.remove(world);
            return;
        }
        Runtime runtime = WORLDS.computeIfAbsent(world, ignored -> new Runtime());
        long now = world.getTime();
        // Four candidates per tick, each sampled roughly once per five seconds.
        // Terrain work is bounded and uses only loaded columns near that player.
        for (int i = 0; i < Math.min(4, players.size()); i++) {
            ServerPlayerEntity player = players.get(Math.floorMod(runtime.cursor++, players.size()));
            if (player.isSpectator()) {
                resetObservation(player);
                continue;
            }
            Long previous = runtime.lastPoll.get(player.getUuid());
            if (previous != null && now >= previous && now - previous < 100) continue;
            runtime.lastPoll.put(player.getUuid(), now);
            HabitatSnapshot snapshot = WatershedManager.inspect(world, player.getBlockPos());
            dev.riversandroots.ecology.RiverHealthSync.sendNearby(player);
            FieldJournalState saved = state(world);
            FieldJournalState.Notes notes = saved.existing(player.getUuid());
            if (notes == null && carriesFieldEquipment(player)) notes = saved.notes(player.getUuid());
            if (notes == null) continue;
            observe(player, player.getBlockPos(), snapshot, notes, saved);
            if (previous == null && notes.project != null) {
                pauseProject(notes.project, saved);
            }
            // Legacy timed projects remain saved for reference; new work is assessed at survey tables.
        }
        if (now % 1200 == 0 && runtime.lastPoll.size() > players.size()) {
            Set<UUID> present =
                    players.stream().map(ServerPlayerEntity::getUuid).collect(Collectors.toSet());
            runtime.lastPoll.keySet().removeIf(uuid -> !present.contains(uuid));
        }
    }

    private static void resetObservation(ServerPlayerEntity player) {
        for (Runtime runtime : WORLDS.values()) runtime.lastPoll.remove(player.getUuid());
        FieldJournalState saved = state(player.getServerWorld());
        var notes = saved.existing(player.getUuid());
        if (notes != null && notes.project != null) pauseProject(notes.project, saved);
    }

    private static void pauseProject(FieldJournalState.Project project, FieldJournalState saved) {
        if (project.progress.lastObservedAt() != -1) {
            project.progress = RestorationPolicy.paused(project.progress);
            saved.markDirty();
        }
    }

    private static boolean carriesFieldEquipment(ServerPlayerEntity player) {
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isOf(JournalItems.FIELD_JOURNAL) || stack.isOf(JournalItems.SURVEY_STAFF)) return true;
        }
        return false;
    }

    public static void openJournal(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        FieldJournalState saved = state(world);
        FieldJournalState.Notes notes = saved.notes(player.getUuid());
        if (notes == null) {
            storageFull(player);
            return;
        }
        HabitatSnapshot snapshot = WatershedManager.inspect(world, player.getBlockPos());
        observe(player, player.getBlockPos(), snapshot, notes, saved);
        grant(player, "field_notes");
        List<String> pages = new ArrayList<>();
        pages.add(
                "RIVERS AND ROOTS\nField journal\n\nDiscoveries: " + notes.discoveries.size() + " / " + ENTRIES.size()
                        + "\nRestored sites: " + notes.completedSites.size()
                        + "\n\nYour field notes record nearby wildlife and plants as you explore. Open this journal to review them."
                        + "\n\nUse a survey staff for a quick habitat reading. Craft a River Survey Table to see the actual waterway from above and complete restoration challenges.");
        pages.add(surveyPage(world, player.getBlockPos(), snapshot));
        pages.add(projectPage(notes));
        for (var entry : ENTRIES.entrySet()) {
            if (notes.discoveries.contains(entry.getKey()))
                pages.add(entry.getValue().title + "\n\n" + entry.getValue().body);
        }
        if (notes.discoveries.size() < ENTRIES.size()) {
            pages.add("Still to discover\n\n"
                    + ENTRIES.entrySet().stream()
                            .filter(entry -> !notes.discoveries.contains(entry.getKey()))
                            .map(entry -> "• " + entry.getValue().title)
                            .collect(Collectors.joining("\n")));
        }
        appendHistory(pages, notes);
        RiverNetworking.openJournal(player, "Field Journal", pages);
    }

    public static void survey(ServerPlayerEntity player, BlockPos pos, boolean beginProject) {
        if (pos.getSquaredDistance(player.getBlockPos()) > 64 * 64
                || !player.getServerWorld().isChunkLoaded(pos)) return;
        ServerWorld world = player.getServerWorld();
        FieldJournalState saved = state(world);
        FieldJournalState.Notes notes = saved.notes(player.getUuid());
        if (notes == null) {
            storageFull(player);
            return;
        }
        HabitatSnapshot snapshot = WatershedManager.inspect(world, pos);
        observe(player, pos, snapshot, notes, saved);
        grant(player, "field_notes");
        if (beginProject) {
            RestorationManager.openNearby(player);
            return;
        }
        RiverNetworking.openJournal(
                player,
                "River Survey",
                List.of(
                        surveyPage(world, pos, snapshot),
                        "Restoration from above\n\nCraft a River Survey Table and place it within 12 blocks of freshwater. Right-click it to lift your actual camera above the connected river or wetland."
                                + "\n\nTrack a challenge, close the view and improve its highlighted habitat. Local tasks pay 5 Marks automatically once; A living river reach pays 10. The task HUD shows the award."
                                + "\n\nThere is no waiting timer. Improve planting diversity, riffles, deeper refuges, connected side pools, woody cover and channel access."));
    }

    /** Retained command alias for worlds upgrading from the old timed project system. */
    public static boolean startProject(ServerPlayerEntity player, BlockPos pos) {
        return RestorationManager.openNearby(player);
    }

    public static boolean abandonProject(ServerPlayerEntity player) {
        var saved = state(player.getServerWorld());
        var notes = saved.existing(player.getUuid());
        if (notes != null && notes.project != null) {
            notes.project = null;
            saved.markDirty();
        }
        player.sendMessage(
                Text.literal(
                        "Restoration now follows the habitat at each River Survey Table. Close its view to leave; discoveries and completed rewards stay saved."),
                false);
        return true;
    }

    public static void showProject(ServerPlayerEntity player) {
        RestorationManager.openNearby(player);
    }

    private static void observe(
            ServerPlayerEntity player,
            BlockPos pos,
            HabitatSnapshot snapshot,
            FieldJournalState.Notes notes,
            FieldJournalState saved) {
        ServerWorld world = player.getServerWorld();
        boolean changed = false;
        if (snapshot.assessed() && snapshot.applicable()) {
            changed |= notes.discoveries.add(snapshot.state().name().toLowerCase(Locale.ROOT));
            ChunkPos chunk = new ChunkPos(pos);
            var survey = new FieldJournalState.Survey(
                    world.getRegistryKey().getValue().toString(),
                    chunk.x,
                    chunk.z,
                    snapshot.state().name(),
                    snapshot.score(),
                    snapshot.waterSamples(),
                    snapshot.openWaterSamples(),
                    snapshot.vegetationSamples(),
                    snapshot.barrierSamples(),
                    snapshot.assessedAt());
            if (notes.history.isEmpty() || !notes.history.getLast().equals(survey)) {
                notes.history.add(survey);
                while (notes.history.size() > 12) notes.history.removeFirst();
                changed = true;
            }
        }
        for (HeronEntity heron : world.getEntitiesByClass(
                HeronEntity.class, player.getBoundingBox().expand(16, 8, 16), e -> e.isAlive())) {
            changed |= notes.discoveries.add(heron.isBaby() ? "heron_chick" : "heron");
            if (heron.isFlying()) changed |= notes.discoveries.add("flight");
            if (heron.isHoldingFish()) changed |= notes.discoveries.add("fishing");
        }
        for (var vole : world.getEntitiesByClass(
                dev.riversandroots.vole.WaterVoleEntity.class,
                player.getBoundingBox().expand(12, 4, 12),
                e -> e.isAlive())) {
            changed |= notes.discoveries.add("water_vole");
            if (!vole.carriedFood().isEmpty()) changed |= notes.discoveries.add("vole_foraging");
        }
        if (!notes.discoveries.contains("river_crews")
                && (!world.getEntitiesByClass(
                                        dev.riversandroots.fishery.FisherySkiffEntity.class,
                                        player.getBoundingBox().expand(12, 6, 12),
                                        e -> e.isAlive() && e.hasCrew())
                                .isEmpty()
                        || !world.getEntitiesByClass(
                                        dev.riversandroots.fishery.FisheryDockhandEntity.class,
                                        player.getBoundingBox().expand(12, 6, 12),
                                        e -> e.isAlive())
                                .isEmpty())) changed |= notes.discoveries.add("river_crews");
        // All thirteen-by-thirteen nearby surface columns, three levels, no unloaded reads.
        // Full column coverage keeps a lone nest or flower from falling between samples.
        for (int dx = -6; dx <= 6; dx++)
            for (int dz = -6; dz <= 6; dz++) {
                int x = pos.getX() + dx, z = pos.getZ() + dz;
                var chunk = world.getChunkManager().getWorldChunk(x >> 4, z >> 4);
                if (chunk == null) continue;
                int surface = chunk.getHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES)
                        .get(x & 15, z & 15);
                if (Math.abs(surface - player.getBlockY()) > 8) continue;
                for (int y = surface; y >= surface - 2; y--) {
                    BlockState block = chunk.getBlockState(new BlockPos(x, y, z));
                    changed |= observeBlock(notes, block);
                }
            }
        // The targeted cell is checked directly so narrow plants cannot fall between sampled columns.
        if (world.isChunkLoaded(pos)) {
            changed |= observeBlock(notes, world.getBlockState(pos));
        }
        if (changed) saved.markDirty();
    }

    private static boolean observeBlock(FieldJournalState.Notes notes, BlockState block) {
        var id = Registries.BLOCK.getId(block.getBlock());
        if (!id.getNamespace().equals(RiversAndRoots.MOD_ID)) return false;
        if (Set.of("reed_bed", "rushes", "marsh_iris").contains(id.getPath()))
            return notes.discoveries.add(id.getPath());
        if (id.getPath().equals("water_vole_burrow")) return notes.discoveries.add("water_vole_burrow");
        if (id.getPath().equals("delivery_landing") || id.getPath().equals("transport_hub"))
            return notes.discoveries.add("river_deliveries");
        if (!block.isOf(Nesting.HERON_NEST)) return false;
        boolean changed = notes.discoveries.add("heron_nest");
        for (var property : block.getProperties()) {
            if (property instanceof IntProperty integer && integer.getName().equals("eggs") && block.get(integer) > 0)
                changed |= notes.discoveries.add("heron_eggs");
        }
        return changed;
    }

    private static String surveyPage(ServerWorld world, BlockPos pos, HabitatSnapshot s) {
        ChunkPos chunk = new ChunkPos(pos);
        String heading = "River survey\nNear X " + (chunk.getStartX() + 8) + ", Z " + (chunk.getStartZ() + 8) + "\n\n";
        if (!s.assessed())
            return heading
                    + "Surveying this stretch...\n\nUse the staff again in a few seconds. Busy areas may take longer to assess.";
        if (!s.applicable())
            return heading
                    + "No suitable freshwater habitat found. Try a riverbank or a larger pond. Dry land and oceans remain neutral.";
        double open = ratio(s.openWaterSamples(), s.waterSamples()),
                green = ratio(s.vegetationSamples(), s.waterSamples());
        double barriers = ratio(s.barrierSamples(), s.waterSamples() * 4);
        String advice = green < .65
                ? "Plant reeds, rushes or marsh iris beside more of the water."
                : open < .35
                        ? "Leave more open water between planted patches."
                        : barriers >= .25
                                ? "Open up constructed barriers along the channel margins."
                                : s.state() != WatershedState.THRIVING
                                        ? "Keep open water and add a little more bank vegetation."
                                        : "A healthy balance of open water and vegetation. Keep caring for this stretch.";
        return heading + title(s.state().name()) + " — habitat " + Math.round(s.score() * 100) + "/100\n"
                + "Open water: " + percent(open) + "\nVegetated water: " + percent(green) + "\nBlocked edges: "
                + percent(barriers)
                + "\nSurvey coverage: " + percent(s.coverage()) + "\n\n" + advice
                + (s.isStale(world.getTime(), WatershedManager.settings().rescanIntervalTicks())
                        ? "\n\nAn updated survey is queued."
                        : "");
    }

    private static String projectPage(FieldJournalState.Notes notes) {
        String text =
                "River Survey Table\n\nRestoration challenges now belong to a craftable survey table beside the river. Its live camera follows the connected waterway and highlights the work to do."
                        + "\n\nLocal tasks pay 5 Marks automatically once; A living river reach pays 10. Collect extra quality-uplift bonuses and your completed plan's plaque at the table."
                        + "\n\nMarks: " + notes.restorationMarks
                        + ". Hood 10; trousers 12; coat 16; waders 20; spade 12; forage 4. Your first 10 earned Marks also grant free forage."
                        + "\n\nRestored sites: " + notes.completedSites.size();
        if (notes.project != null) {
            var c = new ChunkPos(notes.project.chunk);
            text += "\n\nYour earlier project was near X " + (c.getStartX() + 8) + ", Z " + (c.getStartZ() + 8)
                    + ". Place a table on that bank to continue with the new challenges.";
        }
        return text;
    }

    private static void appendHistory(List<String> pages, FieldJournalState.Notes notes) {
        int shown = 0;
        for (int i = notes.history.size() - 1; i >= 0 && shown < 4; i--, shown++) {
            var s = notes.history.get(i);
            pages.add("Recent river survey\nX " + ((s.chunkX() << 4) + 8) + ", Z " + ((s.chunkZ() << 4) + 8)
                    + "\n" + s.dimension() + "\n\n" + title(s.state()) + " — habitat " + Math.round(s.score() * 100)
                    + "/100"
                    + "\nOpen water: " + percent(ratio(s.open(), s.water())) + "\nVegetated water: "
                    + percent(ratio(s.vegetation(), s.water()))
                    + "\nBlocked edges: " + percent(ratio(s.barriers(), s.water() * 4)) + "\n\nRecorded on world day "
                    + (s.assessedAt() / 24000 + 1) + ".");
        }
    }

    private static double ratio(int numerator, int denominator) {
        return denominator <= 0 ? 0 : Math.clamp(numerator / (double) denominator, 0, 1);
    }

    private static String percent(double fraction) {
        return Math.round(fraction * 100) + "%";
    }

    private static String title(String value) {
        return value.isEmpty()
                ? value
                : value.substring(0, 1).toUpperCase(Locale.ROOT)
                        + value.substring(1).toLowerCase(Locale.ROOT);
    }

    private static void storageFull(ServerPlayerEntity player) {
        player.sendMessage(
                Text.literal(
                        "This world's field journal records are full. You can still inspect habitat with /riversandroots."),
                false);
    }

    private static void grant(ServerPlayerEntity player, String path) {
        var advancement = player.getServer().getAdvancementLoader().get(RiversAndRoots.id("restoration/" + path));
        if (advancement != null) player.getAdvancementTracker().grantCriterion(advancement, "complete");
    }
}
