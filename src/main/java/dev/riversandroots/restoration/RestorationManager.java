package dev.riversandroots.restoration;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.engineering.BeaverSiteSurvey;
import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.network.RestorationTrackingPayload;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.HabitatScanner;
import dev.riversandroots.restoration.core.Observed;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import org.jetbrains.annotations.Nullable;

/**
 * Bounded surveys, independent fieldwork tracking and server-verified cumulative tier rewards, for every ecosystem.
 * Table-level calls act on the table's selected project; the {@link SurveyProject} overloads act on one project.
 */
public final class RestorationManager {
    public static final String EXPLORATION_KEY = "survey_frontier";
    public static final long MAX_FIELD_OBSERVATION_AGE = 6000;
    private static final Map<ServerWorld, Work> WORLDS = new IdentityHashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Tracking> TRACKING = new HashMap<>();
    private static final Map<ServerWorld, Integer> SITE_CURSORS = new IdentityHashMap<>();
    private static final int MAX_SITE_REQUESTS = 8,
            MAX_ACTIVE_SITE_JOBS = 2,
            SITE_WORLD_BUDGET = 512,
            SITE_JOB_BUDGET = 256;
    private static long nextSiteOrder;
    // Only the table's own chunk is retained during nearby fieldwork. The habitat is explored normally.
    private static final ChunkTicketType<UUID> FIELDWORK_TICKET =
            ChunkTicketType.create("riversandroots_fieldwork", UUID::compareTo, 120);

    /** All ecosystems' survey jobs share one queue and one column budget per world. */
    private record JobKey(long table, String ecosystem) {
        static JobKey of(SurveyProject project) {
            return new JobKey(project.pos().asLong(), project.ecosystem().id());
        }
    }

    private static final class Work {
        final Map<JobKey, Job> jobs = new LinkedHashMap<>();
        final ArrayDeque<JobKey> queue = new ArrayDeque<>();
    }

    private record Job(SurveyProject project, HabitatScanner scanner) {}

    private static final class Session {
        final UUID id = UUID.randomUUID();
        final ServerWorld world;
        final BlockPos table;
        final RiverSurveyTableBlockEntity sourceTable;
        long lastSent = -100000, lastAction = -100000, lastRevision = -1, lastFishSent = -100000;
        boolean pendingClaim;
        boolean sitesRequested;

        @Nullable
        BeaverSiteSurvey siteSurvey;

        int siteRange;
        long siteScope, siteObservedRevision = Long.MIN_VALUE, siteGeneration, siteQueueOrder;
        long lastSiteSent = -100000, lastSiteRevision = Long.MIN_VALUE;

        Session(ServerWorld world, RiverSurveyTableBlockEntity table) {
            this.world = world;
            this.table = table.getPos().toImmutable();
            this.sourceTable = table;
        }
    }

    private static final class Tracking {
        final Session session;
        final String key;
        /** The ecosystem whose plan the tracked task belongs to. */
        final String ecosystem;

        long lastSent = -100000, lastTicket = -100000, lastRevision = -1;

        Tracking(Session session, String key, Ecosystem ecosystem) {
            this.session = session;
            this.key = key;
            this.ecosystem = ecosystem.id();
        }

        SurveyProject project(RiverSurveyTableBlockEntity table) {
            return Ecosystems.get(ecosystem).map(table::project).orElse(table.river());
        }
    }

    private RestorationManager() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(RestorationManager::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> {
            WORLDS.remove(world);
            SITE_CURSORS.remove(world);
            LiveFieldwork.unload(world);
            SESSIONS.values().removeIf(s -> s.world == world);
            TRACKING.values().removeIf(t -> t.session.world == world);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            WORLDS.clear();
            SITE_CURSORS.clear();
            LiveFieldwork.clear();
            SESSIONS.clear();
            TRACKING.clear();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            forgetSession(handler.player.getUuid());
            releaseTracking(handler.player.getUuid());
        });
        ServerPlayNetworking.registerGlobalReceiver(RestorationActionPayload.ID, (payload, context) -> context.server()
                .execute(() -> handleAction(context.player(), payload)));
    }

    @Nullable
    public static UUID open(ServerPlayerEntity player, BlockPos pos) {
        ServerWorld world = player.getServerWorld();
        var table = table(world, pos);
        if (table == null || !canUse(player, world, pos)) return null;
        if (!ServerPlayNetworking.canSend(player, RestorationPayload.ID)) {
            player.sendMessage(
                    Text.literal("Update Rivers and Roots on the client and server to use river surveys."), false);
            return null;
        }
        RiverkeeperRewardService.exchangeLegacy(player);
        forgetSession(player.getUuid());
        Session session = new Session(world, table);
        SESSIONS.put(player.getUuid(), session);
        chooseDefaultEcosystem(world, table);
        requestSurvey(world, table.selected(), false);
        send(player, session, table, true);
        Tracking tracking = TRACKING.get(player.getUuid());
        if (tracking != null) sendTracking(player, tracking, table(tracking.session.world, tracking.session.table));
        return session.id;
    }

    /**
     * A table that has never surveyed anything opens on rivers beside exposed freshwater, otherwise on woodland
     * beside canopy, otherwise on rivers. A player's choice, or any survey, settles it.
     */
    static void chooseDefaultEcosystem(ServerWorld world, RiverSurveyTableBlockEntity table) {
        if (!table.needsDefaultEcosystem()) return;
        table.defaultEcosystemChosen();
        if (exposedWaterNear(world, table.getPos(), 12)) return;
        if (dev.riversandroots.restoration.woodland.WoodlandEcology.canopyNear(world, table.getPos(), 12))
            table.select(Ecosystems.woodland());
    }

    private static boolean exposedWaterNear(ServerWorld world, BlockPos center, int radius) {
        var pos = new BlockPos.Mutable();
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                int x = center.getX() + dx, z = center.getZ() + dz;
                var chunk = world.getChunkManager().getWorldChunk(x >> 4, z >> 4);
                if (chunk == null) continue;
                int y = chunk.sampleHeightmap(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
                var state = chunk.getBlockState(pos.set(x, y, z));
                if (!state.getFluidState().isIn(net.minecraft.registry.tag.FluidTags.WATER)) continue;
                var biome = chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2);
                if (!biome.isIn(net.minecraft.registry.tag.BiomeTags.IS_OCEAN)) return true;
            }
        return false;
    }

    public static boolean openNearby(ServerPlayerEntity player) {
        RiverSurveyTableBlockEntity nearest = null;
        double distance = 65;
        BlockPos origin = player.getBlockPos();
        ServerWorld world = player.getServerWorld();
        for (BlockPos pos : BlockPos.iterate(origin.add(-8, -4, -8), origin.add(8, 4, 8))) {
            if (origin.getSquaredDistance(pos) > 64) continue;
            var found = table(world, pos);
            if (found != null && origin.getSquaredDistance(pos) < distance) {
                nearest = found;
                distance = origin.getSquaredDistance(pos);
            }
        }
        if (nearest != null) {
            open(player, nearest.getPos());
            return true;
        }
        player.sendMessage(
                Text.literal(
                        "Craft a River Survey Table beside water. Choose a size, inspect local improvements and track one while you work."),
                false);
        return false;
    }

    @Nullable
    private static RiverSurveyTableBlockEntity table(ServerWorld world, BlockPos pos) {
        return world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                        && world.getBlockEntity(pos) instanceof RiverSurveyTableBlockEntity t
                        && !t.isRemoved()
                ? t
                : null;
    }

    private static boolean canUse(ServerPlayerEntity player, ServerWorld world, BlockPos pos) {
        return player.isAlive()
                && !player.isSpectator()
                && player.getServerWorld() == world
                && player.squaredDistanceTo(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64;
    }

    private static boolean canTrack(ServerPlayerEntity player, Tracking tracking, RiverSurveyTableBlockEntity table) {
        if (table == null
                || table != tracking.session.sourceTable
                || !player.isAlive()
                || player.isSpectator()
                || player.getServerWorld() != tracking.session.world) return false;
        double dx = player.getX() - table.getPos().getX(),
                dz = player.getZ() - table.getPos().getZ();
        int distance = tracking.project(table).range() + 64;
        return dx * dx + dz * dz <= (double) distance * distance;
    }

    /** Requests the table's river survey, which the fishery and other river features read. */
    public static void requestSurvey(ServerWorld world, RiverSurveyTableBlockEntity table, boolean force) {
        requestSurvey(world, table.river(), force);
    }

    public static void requestSurvey(ServerWorld world, SurveyProject project, boolean force) {
        long now = world.getTime();
        var table = project.table();
        if (table.isRemoved() || !world.isChunkLoaded(table.getPos())) return;
        if (!force
                && now >= project.lastRequest()
                && now - project.lastRequest() < RiversAndRoots.CONFIG.restorationRescanTicks) return;
        Work work = WORLDS.computeIfAbsent(world, ignored -> new Work());
        JobKey key = JobKey.of(project);
        if (work.jobs.containsKey(key)) return;
        if (work.jobs.size() >= 32) {
            project.cancelScan(project.ecosystem().style().busyMessage());
            return;
        }
        project.beginScan(now);
        work.jobs.put(
                key,
                new Job(
                        project,
                        project.ecosystem()
                                .newSurvey(world, table.getPos(), project.seed(), project.range(), project.section())));
        work.queue.addLast(key);
    }

    private static void cancelSurvey(ServerWorld world, SurveyProject project) {
        Work work = WORLDS.get(world);
        if (work != null) {
            JobKey key = JobKey.of(project);
            work.jobs.remove(key);
            work.queue.removeIf(key::equals);
        }
    }

    private static void tick(ServerWorld world) {
        Work work = WORLDS.get(world);
        if (work != null) {
            int budget = RiversAndRoots.CONFIG.restorationColumnsPerTick;
            while (budget > 0 && !work.queue.isEmpty()) {
                JobKey key = work.queue.removeFirst();
                Job job = work.jobs.get(key);
                if (job == null) {
                    budget--;
                    continue;
                }
                var table = job.project.table();
                if (table(world, BlockPos.fromLong(key.table())) != table) {
                    work.jobs.remove(key);
                    budget--;
                    continue;
                }
                int used = job.scanner.step(Math.min(budget, 32));
                budget -= Math.max(1, used);
                if (job.scanner.isDone()) {
                    job.project.accept(job.scanner.result());
                    work.jobs.remove(key);
                    for (ServerPlayerEntity player : world.getPlayers()) {
                        Session session = SESSIONS.get(player.getUuid());
                        if (session != null
                                && session.world == world
                                && session.table.asLong() == key.table()
                                && canUse(player, world, session.table)) {
                            if (session.pendingClaim && table.selected() == job.project) {
                                session.pendingClaim = false;
                                claimReward(player, table);
                            }
                            send(player, session, table, false);
                        }
                        Tracking tracking = TRACKING.get(player.getUuid());
                        if (tracking != null
                                && tracking.session.world == world
                                && tracking.session.table.asLong() == key.table())
                            sendTracking(player, tracking, table);
                    }
                } else work.queue.addLast(key);
            }
            if (work.jobs.isEmpty()) WORLDS.remove(world);
        }
        // Local field changes must not wait behind cache indexing and traversal
        // of an entire large habitat. Refresh them before sending either UI.
        for (ServerPlayerEntity player : world.getPlayers()) {
            Tracking tracking = TRACKING.get(player.getUuid());
            if (tracking == null || tracking.session.world != world) continue;
            var table = table(world, tracking.session.table);
            if (canTrack(player, tracking, table))
                LiveFieldwork.watch(world, tracking.project(table), tracking.key, player.getBlockPos());
        }
        LiveFieldwork.tick(world);
        for (ServerPlayerEntity player : world.getPlayers()) {
            Session session = SESSIONS.get(player.getUuid());
            if (session != null) {
                var table = table(session.world, session.table);
                if (!canUse(player, session.world, session.table) || table != session.sourceTable)
                    close(player, session);
                else if (world.getTime() - session.lastSent >= 200
                        || world.getTime() < session.lastSent
                        || table.revision() != session.lastRevision) send(player, session, table, false);
                else if (world.getTime() - session.lastFishSent >= 40 || world.getTime() < session.lastFishSent)
                    sendFishPatches(player, session, table);
            }
            Tracking tracking = TRACKING.get(player.getUuid());
            if (tracking == null) continue;
            var table = table(tracking.session.world, tracking.session.table);
            if (!canTrack(player, tracking, table)) {
                clearTracking(player, "Tracking ended: return to the table to choose a task again.");
                continue;
            }
            long now = world.getTime();
            if (now - tracking.lastTicket >= 40 || now < tracking.lastTicket) {
                world.getChunkManager()
                        .addTicket(FIELDWORK_TICKET, new ChunkPos(tracking.session.table), 0, player.getUuid());
                tracking.lastTicket = now;
                requestSurvey(world, tracking.project(table), false);
            }
            if (table.revision() != tracking.lastRevision || now - tracking.lastSent >= 40 || now < tracking.lastSent)
                sendTracking(player, tracking, table);
        }
        tickBeaverSites(world);
    }

    public static void handleAction(ServerPlayerEntity player, RestorationActionPayload action) {
        Session session = SESSIONS.get(player.getUuid());
        Tracking tracking = TRACKING.get(player.getUuid());
        boolean cameraMatches =
                session != null && session.id.equals(action.session()) && session.table.equals(action.table());
        boolean trackMatches = tracking != null
                && tracking.session.id.equals(action.session())
                && tracking.session.table.equals(action.table());
        if (action.action() == RestorationActionPayload.UNTRACK) {
            if (cameraMatches || trackMatches) clearTracking(player, "Task tracking cleared.");
            return;
        }
        if (!cameraMatches) return;
        if (action.action() == RestorationActionPayload.CLOSE) {
            forgetSession(player.getUuid());
            return;
        }
        var table = table(session.world, session.table);
        if (table != session.sourceTable || !canUse(player, session.world, session.table)) {
            close(player, session);
            return;
        }
        if (action.action() == RestorationActionPayload.REQUEST_FISH_PATCHES) {
            long now = session.world.getTime();
            if (now < session.lastFishSent || now - session.lastFishSent >= 20) sendFishPatches(player, session, table);
            return;
        }
        if (action.action() == RestorationActionPayload.REQUEST_BEAVER_SITES) {
            if (!ServerPlayNetworking.canSend(player, BeaverSitesPayload.ID)) return;
            long now = session.world.getTime();
            if (session.sitesRequested) {
                if (now < session.lastSiteSent || now - session.lastSiteSent >= 20)
                    sendBeaverSites(player, session, table);
                return;
            }
            long requested = SESSIONS.values().stream()
                    .filter(s -> s.world == session.world && s.sitesRequested)
                    .count();
            if (requested >= MAX_SITE_REQUESTS) {
                if (now < session.lastSiteSent || now - session.lastSiteSent >= 20) {
                    ServerPlayNetworking.send(
                            player,
                            new BeaverSitesPayload(
                                    session.id,
                                    table.revision(),
                                    table.selectedRange(),
                                    BeaverSitesPayload.UNAVAILABLE,
                                    0,
                                    0,
                                    "Other players are assessing beaver habitat. Reopen this tab shortly to request a place in the queue.",
                                    List.of()));
                    session.lastSiteSent = now;
                }
                return;
            }
            session.sitesRequested = true;
            resetBeaverSites(session, table.selectedRange());
            sendBeaverSites(player, session, table);
            return;
        }
        if (action.action() == RestorationActionPayload.SET_ECOSYSTEM) {
            var next = Ecosystems.get(action.ecosystem()).orElse(null);
            if (next == null || table.selected().ecosystem() == next) return;
            long now = session.world.getTime();
            if (now >= session.lastAction && now - session.lastAction < 20) return;
            session.lastAction = now;
            // Both projects keep their plans; tracking on this table is cleared, as a size change does.
            for (ServerPlayerEntity viewer : session.world.getPlayers()) {
                Tracking t = TRACKING.get(viewer.getUuid());
                if (t != null && t.session.table.equals(session.table) && t.session.world == session.world)
                    clearTracking(viewer, "The table now shows another survey; choose an improvement there.");
                Session other = SESSIONS.get(viewer.getUuid());
                if (other != null && other.world == session.world && other.table.equals(session.table))
                    other.pendingClaim = false;
            }
            table.select(next);
            requestSurvey(session.world, table.selected(), false);
            send(player, session, table, false);
            return;
        }
        var project = action.ecosystem().isEmpty()
                ? table.selected()
                : Ecosystems.get(action.ecosystem()).map(table::project).orElse(null);
        if (project == null) return;
        if (action.action() == RestorationActionPayload.TRACK) {
            if (taskView(project, action.taskKey()) == null) return;
            releaseTracking(player.getUuid());
            Tracking next = new Tracking(session, action.taskKey(), project.ecosystem());
            TRACKING.put(player.getUuid(), next);
            session.world
                    .getChunkManager()
                    .addTicket(FIELDWORK_TICKET, new ChunkPos(session.table), 0, player.getUuid());
            next.lastTicket = session.world.getTime();
            LiveFieldwork.watch(session.world, project, action.taskKey(), player.getBlockPos());
            sendTracking(player, next, table);
            send(player, session, table, false);
            return;
        }
        long now = session.world.getTime();
        if (now >= session.lastAction && now - session.lastAction < 20) return;
        session.lastAction = now;
        if (action.action() == RestorationActionPayload.SET_RANGE) {
            RestorationTier size = null;
            for (var tier : RestorationTier.values())
                if (project.ecosystem().tier(tier).range() == action.range()) size = tier;
            if (size == null || action.range() == project.range()) return;
            cancelSurvey(session.world, project);
            // Beaver sites follow the river project's size only.
            if (project == table.river()) invalidateBeaverSites(session.world, session.table, action.range());
            for (ServerPlayerEntity viewer : session.world.getPlayers()) {
                Tracking t = TRACKING.get(viewer.getUuid());
                if (t != null
                        && t.session.table.equals(session.table)
                        && t.session.world == session.world
                        && t.ecosystem.equals(project.ecosystem().id()))
                    clearTracking(viewer, "Project size changed; choose an improvement from the new survey.");
                Session other = SESSIONS.get(viewer.getUuid());
                if (other != null && other.world == session.world && other.table.equals(session.table))
                    other.pendingClaim = false;
            }
            project.selectSize(size);
            requestSurvey(session.world, project, true);
        } else if (action.action() == RestorationActionPayload.REFRESH) {
            if (project == table.river()) invalidateBeaverSites(session.world, session.table, table.selectedRange());
            requestSurvey(session.world, project, true);
        } else if (action.action() == RestorationActionPayload.CLAIM) {
            session.pendingClaim = true;
            requestSurvey(session.world, project, true);
        } else if (action.action() == RestorationActionPayload.REDEEM) redeemReward(player, table, action.taskKey());
        send(player, session, table, false);
    }

    /** Claims the table's selected project. */
    public static boolean claimReward(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return claimReward(player, table.selected());
    }

    public static boolean claimReward(ServerPlayerEntity player, SurveyProject project) {
        ServerWorld world = player.getServerWorld();
        var table = project.table();
        if (!canUse(player, world, table.getPos())
                || table(world, table.getPos()) != table
                || project.scanning()
                || project.plan() == null
                || project.section() == null
                || project.assessment() == null) return false;
        var section = project.section();
        var style = project.ecosystem().style();
        var eligible = project.eligibility(section);
        if (!eligible.eligible() || section.missingColumns() > 0 || section.capacityLimited()) {
            player.sendMessage(Text.literal(style.claimFirstMessage() + eligible.message()), true);
            return false;
        }
        if (!sufficientlyRecent(project, world.getTime())) {
            requestSurvey(world, project, true);
            player.sendMessage(Text.literal(style.revisitMessage()), true);
            return false;
        }
        int awarded =
                RestorationTaskRewards.awardVerified(player, project) + RiverkeeperRewardService.award(player, project);
        // The plaque still celebrates a finished plan; Marks can be claimed during the work.
        boolean completed = project.assessment().complete()
                && RiverkeeperRewardService.completeProject(player, project, siteKey(world, project));
        if (completed) project.ecosystem().projectCompleted(player, awarded > 0);
        if (awarded <= 0 && !completed) {
            player.sendMessage(
                    Text.literal(
                            "Completed tasks pay automatically once. There is no additional quality-uplift bonus to collect yet."),
                    true);
            return false;
        }
        return true;
    }

    /** The selected project's quality-uplift preview. */
    public static RiverkeeperRewardService.RewardPreview rewardPreview(
            ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return RiverkeeperRewardService.preview(player, table.selected());
    }

    public static int marks(ServerPlayerEntity player) {
        return RiverkeeperRewardService.marks(player);
    }

    /**
     * Award only from an authorized table interaction or ongoing fieldwork, never arbitrary remote tables. Every
     * project on the table pays its own verified tasks.
     */
    public static int awardTaskMarks(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        var world = player.getServerWorld();
        Tracking tracking = TRACKING.get(player.getUuid());
        if (table(world, table.getPos()) != table
                || !canUse(player, world, table.getPos())
                        && (tracking == null
                                || tracking.session.sourceTable != table
                                || !canTrack(player, tracking, table))) return 0;
        int awarded = 0;
        for (var project : table.projects()) awarded += RestorationTaskRewards.awardVerified(player, project);
        return awarded;
    }

    public static boolean redeemReward(ServerPlayerEntity player, RiverSurveyTableBlockEntity table, String key) {
        return table(player.getServerWorld(), table.getPos()) == table
                && canUse(player, player.getServerWorld(), table.getPos())
                && RiverkeeperRewardService.redeem(player, key);
    }

    /** Whether the river project's survey is recent enough to pay. */
    public static boolean sufficientlyRecent(RiverSurveyTableBlockEntity table, long now) {
        return sufficientlyRecent(table.river(), now);
    }

    public static boolean sufficientlyRecent(SurveyProject project, long now) {
        var section = project.section();
        if (section == null) return false;
        long age = now - section.surveyedAt();
        return age >= 0
                && age <= 200
                && section.maxObservationAge(now) <= MAX_FIELD_OBSERVATION_AGE + project.acceptedScanDuration();
    }

    private static String siteKey(ServerWorld world, SurveyProject project) {
        return world.getRegistryKey().getValue() + ":" + new ChunkPos(project.seed()).toLong();
    }

    public static String rewardTitle(RestorationTier tier) {
        return "Restoration Marks";
    }

    /** The river's reward description; each ecosystem's own is in its survey style. */
    public static String rewardDescription(RestorationTier tier) {
        return Ecosystems.river().style().rewardDescription();
    }

    /** The selected project's tasks. */
    public static List<RestorationPayload.TaskView> taskViews(RiverSurveyTableBlockEntity table) {
        return taskViews(table.selected());
    }

    public static List<RestorationPayload.TaskView> taskViews(SurveyProject project) {
        var assessment = project.assessment();
        if (assessment == null && project.plan() != null && project.section() != null)
            assessment = project.ecosystem().planner().assess(project.plan(), project.section());
        if (assessment == null) return List.of(exploration(project));
        List<RestorationPayload.TaskView> tasks = new ArrayList<>(assessment.tasks().stream()
                .map(t -> {
                    var live = LiveFieldwork.task(project, t.goal().key());
                    return live != null
                            ? live
                            : new RestorationPayload.TaskView(
                                    t.goal().key(),
                                    t.title(),
                                    t.instruction(),
                                    t.current(),
                                    t.required(),
                                    t.complete(),
                                    t.color(),
                                    t.targets());
                })
                .toList());
        if (requiresFieldSurvey(project)) tasks.add(0, exploration(project));
        return List.copyOf(tasks);
    }

    public static List<RestorationPayload.TaskView> taskViews(
            ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return taskViews(player, table.selected());
    }

    public static List<RestorationPayload.TaskView> taskViews(ServerPlayerEntity player, SurveyProject project) {
        return RestorationTaskRewards.decorate(player, project, taskViews(project));
    }

    @Nullable
    private static RestorationPayload.TaskView taskView(SurveyProject project, String key) {
        if (EXPLORATION_KEY.equals(key)) return exploration(project);
        return taskViews(project).stream()
                .filter(t -> t.key().equals(key))
                .findFirst()
                .orElse(null);
    }

    private static RestorationPayload.TaskView exploration(SurveyProject project) {
        var section = project.section();
        var style = project.ecosystem().style();
        boolean complete = project.plan() != null && !requiresFieldSurvey(project);
        int required = project.tier().minSpan();
        int current = complete ? required : section == null ? 0 : Math.min(required - 1, section.maxPathDistance());
        List<BlockPos> targets = section == null ? List.of(project.pos()) : section.missingTargetPositions();
        if (targets.isEmpty() && oldFieldEvidence(project)) targets = olderTargets(project);
        if (targets.isEmpty())
            targets = section == null || section.columns().isEmpty()
                    ? List.of(project.pos())
                    : List.of(section.columns().getLast().pos());
        String instruction = complete
                ? "Survey complete. Return to the table and choose a local improvement to track."
                : (oldFieldEvidence(project)
                                ? "Some field observations are old. Track this task and revisit the marked sections, then return to the table. "
                                : style.frontierInstruction())
                        + (section == null
                                ? "Wait for the first scan."
                                : project.eligibility(section).message());
        return new RestorationPayload.TaskView(
                EXPLORATION_KEY,
                style.explorationTitle(),
                instruction,
                current,
                required,
                complete,
                style.explorationColour(),
                targets);
    }

    private static long observationNow(SurveyProject project) {
        return project.world() == null
                ? project.section().surveyedAt()
                : project.world().getTime();
    }

    private static boolean oldFieldEvidence(SurveyProject project) {
        return !project.scanning()
                && project.section() != null
                && project.section().maxObservationAge(observationNow(project))
                        > MAX_FIELD_OBSERVATION_AGE + project.acceptedScanDuration();
    }

    private static boolean requiresFieldSurvey(SurveyProject project) {
        var section = project.section();
        return section == null
                || section.missingColumns() > 0
                || section.capacityLimited()
                || !project.eligibility(section).eligible()
                || oldFieldEvidence(project);
    }

    private record OldSite(BlockPos pos, long observed) {}

    private static List<BlockPos> olderTargets(SurveyProject project) {
        var section = project.section();
        Map<Long, OldSite> chunks = new HashMap<>();
        long oldestAllowed = observationNow(project) - MAX_FIELD_OBSERVATION_AGE - project.acceptedScanDuration();
        for (Observed c : section.columns())
            offerOlder(chunks, c.pos(), c.observedAt() < 0 ? section.surveyedAt() : c.observedAt(), oldestAllowed);
        for (Observed b : section.context())
            offerOlder(chunks, b.pos(), b.observedAt() < 0 ? section.surveyedAt() : b.observedAt(), oldestAllowed);
        return chunks.values().stream()
                .sorted(Comparator.comparingLong(OldSite::observed))
                .limit(16)
                .map(OldSite::pos)
                .toList();
    }

    private static void offerOlder(Map<Long, OldSite> chunks, BlockPos pos, long observed, long oldestAllowed) {
        if (observed >= oldestAllowed) return;
        long key = ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
        OldSite old = chunks.get(key);
        if (old == null || observed < old.observed) chunks.put(key, new OldSite(pos, observed));
    }

    private static void send(
            ServerPlayerEntity player, Session session, RiverSurveyTableBlockEntity table, boolean open) {
        if (!ServerPlayNetworking.canSend(player, RestorationPayload.ID)) return;
        awardTaskMarks(player, table);
        var project = table.selected();
        var style = project.ecosystem().style();
        var reward = RiverkeeperRewardService.preview(player, project);
        var section = project.section();
        var assessment = project.assessment();
        var eligibility = section == null ? null : project.eligibility(section);
        int status = project.scanning()
                ? RestorationPayload.SCANNING
                : section == null || section.columns().size() < 4
                        ? RestorationPayload.NO_WATER
                        : RestorationPayload.READY;
        Tracking tracking = TRACKING.get(player.getUuid());
        String tracked = tracking != null
                        && tracking.session.world == session.world
                        && tracking.session.table.equals(session.table)
                        && tracking.ecosystem.equals(project.ecosystem().id())
                ? tracking.key
                : "";
        boolean eligible = eligibility != null
                && eligibility.eligible()
                && section.missingColumns() == 0
                && !section.capacityLimited();
        String tierMessage = eligibility == null ? "Surveying this project size…" : eligibility.message();
        if (section != null && section.missingColumns() > 0)
            tierMessage += " Explore the unknown frontier to complete the selection.";
        boolean completedClaim = project.seed() != null
                && RiverkeeperRewardService.completionClaimed(player, project, siteKey(session.world, project));
        var payload = new RestorationPayload(
                session.id,
                session.table,
                project.seed() == null ? session.table : project.seed(),
                project.range(),
                status,
                project.progress(),
                LiveFieldwork.quality(project, assessment == null ? 0 : assessment.quality()),
                table.revision(),
                open,
                section != null && section.limited(),
                section != null && (section.unloadedEdges() || section.retainedColumns() > 0),
                completedClaim,
                project.message(),
                section == null
                        ? List.of()
                        : section.columns().stream()
                                .flatMap(c -> c.columnsCovered().stream())
                                .toList(),
                taskViews(player, project),
                eligible,
                tierMessage,
                rewardTitle(project.size()),
                project.ecosystem().style().rewardDescription(),
                tracked,
                reward.balance(),
                reward.baselineQuality(),
                reward.uplift(),
                reward.availableMarks(),
                project.ecosystem().id(),
                ecosystemChoices(),
                sizeOptions(project.ecosystem()),
                style.surveyTitle(),
                style.unitLabel(),
                style.outlineColour(),
                style.showsRiverTabs());
        ServerPlayNetworking.send(player, payload);
        // Beaver and fishery views read river evidence, so they are sent only while the river is shown.
        boolean river = project == table.river();
        if (river) {
            dev.riversandroots.network.BeaverSurveyPayload.send(player, payload);
            sendFishPatches(player, session, table);
        }
        session.lastSent = session.world.getTime();
        session.lastRevision = table.revision();
        if (river && session.sitesRequested) sendBeaverSites(player, session, table);
    }

    private static List<RestorationPayload.Choice> ecosystemChoices() {
        return Ecosystems.all().stream()
                .map(e -> new RestorationPayload.Choice(e.id(), e.title()))
                .toList();
    }

    private static List<RestorationPayload.SizeOption> sizeOptions(Ecosystem ecosystem) {
        List<RestorationPayload.SizeOption> sizes = new ArrayList<>();
        for (var size : RestorationTier.values())
            sizes.add(new RestorationPayload.SizeOption(
                    size.displayName(), ecosystem.tier(size).range()));
        return sizes;
    }

    private static void sendFishPatches(ServerPlayerEntity player, Session session, RiverSurveyTableBlockEntity table) {
        dev.riversandroots.network.FisherySurveyPayload.send(player, session.id, table);
        session.lastFishSent = session.world.getTime();
    }

    private static void sendTracking(
            ServerPlayerEntity player, Tracking tracking, @Nullable RiverSurveyTableBlockEntity table) {
        if (table == null
                || !canTrack(player, tracking, table)
                || !ServerPlayNetworking.canSend(player, RestorationTrackingPayload.ID)) return;
        awardTaskMarks(player, table);
        RiverkeeperRewardService.observe(player, tracking.project(table));
        var payload = trackingSnapshot(player, tracking, table);
        if (payload == null) {
            clearTracking(player, "This plan changed. Choose another improvement at the table.");
            return;
        }
        ServerPlayNetworking.send(player, payload);
        tracking.lastSent = tracking.session.world.getTime();
        tracking.lastRevision = table.revision();
    }
    /** Same immutable snapshot sent to the HUD, exposed for server integrations and regression checks. */
    @Nullable
    public static RestorationTrackingPayload trackingView(ServerPlayerEntity player) {
        Tracking tracking = TRACKING.get(player.getUuid());
        if (tracking == null) return null;
        var table = table(tracking.session.world, tracking.session.table);
        return canTrack(player, tracking, table) ? trackingSnapshot(player, tracking, table) : null;
    }

    @Nullable
    private static RestorationTrackingPayload trackingSnapshot(
            ServerPlayerEntity player, Tracking tracking, RiverSurveyTableBlockEntity table) {
        var project = tracking.project(table);
        var task = taskView(project, tracking.key);
        if (task == null) return null;
        task = RestorationTaskRewards.decorate(player, project, List.of(task)).getFirst();
        boolean live = LiveFieldwork.checked(project, tracking.key);
        String message = task.complete() && (live || !project.scanning())
                ? "Improvement complete — keep its habitat intact."
                : live
                        ? "Live field progress — placements and habitat changes update automatically."
                        : project.scanning()
                                ? "Checking nearby field progress…"
                                : "Work at the marked blocks; the table checks your changes automatically.";
        if (!live
                && !project.scanning()
                && project.section() != null
                && !task.targets().isEmpty()
                && !project.section()
                        .isFreshAt(
                                task.targets().getFirst(),
                                8,
                                tracking.session.world.getTime(),
                                MAX_FIELD_OBSERVATION_AGE + project.acceptedScanDuration()))
            message = "Walk to the marked site to refresh its field observations.";
        return new RestorationTrackingPayload(
                tracking.session.id,
                tracking.session.table,
                tracking.session.world.getRegistryKey().getValue(),
                project.range(),
                project.scanning() && !live ? RestorationTrackingPayload.SCANNING : RestorationTrackingPayload.ACTIVE,
                table.revision(),
                message,
                task,
                project.ecosystem().id(),
                project.ecosystem().style().outlineColour());
    }

    private static void releaseTracking(UUID player) {
        Tracking tracking = TRACKING.remove(player);
        if (tracking != null)
            tracking.session
                    .world
                    .getChunkManager()
                    .removeTicket(FIELDWORK_TICKET, new ChunkPos(tracking.session.table), 0, player);
    }

    private static void clearTracking(ServerPlayerEntity player, String message) {
        Tracking tracking = TRACKING.get(player.getUuid());
        if (tracking == null) return;
        releaseTracking(player.getUuid());
        if (ServerPlayNetworking.canSend(player, RestorationTrackingPayload.ID))
            ServerPlayNetworking.send(
                    player,
                    new RestorationTrackingPayload(
                            tracking.session.id,
                            tracking.session.table,
                            tracking.session.world.getRegistryKey().getValue(),
                            50,
                            RestorationTrackingPayload.CLEARED,
                            Long.MAX_VALUE,
                            message,
                            null));
    }

    @Nullable
    public static String trackedTaskKey(ServerPlayerEntity player) {
        Tracking tracking = TRACKING.get(player.getUuid());
        return tracking == null ? null : tracking.key;
    }
    /** Current authorised optional assessment, without starting work or requesting terrain. */
    @Nullable
    public static BeaverSitesPayload beaverSitesView(ServerPlayerEntity player) {
        Session session = SESSIONS.get(player.getUuid());
        if (session == null || !session.sitesRequested || !canUse(player, session.world, session.table)) return null;
        var table = table(session.world, session.table);
        return table == session.sourceTable ? beaverSitesSnapshot(session, table) : null;
    }
    /** Identifies fresh jobs so unchanged table observations can be checked without mutating them. */
    public static long beaverSitesGeneration(ServerPlayerEntity player) {
        Session session = SESSIONS.get(player.getUuid());
        return session != null && session.siteSurvey != null && beaverSitesView(player) != null
                ? session.siteGeneration
                : 0;
    }

    private static void resetBeaverSites(Session session, int range) {
        session.siteSurvey = null;
        session.siteRange = range;
        session.siteScope = 0;
        session.siteObservedRevision = Long.MIN_VALUE;
        session.lastSiteSent = -100000;
        session.lastSiteRevision = Long.MIN_VALUE;
        session.siteQueueOrder = ++nextSiteOrder;
    }

    private static void invalidateBeaverSites(ServerWorld world, BlockPos table, int range) {
        for (Session session : SESSIONS.values())
            if (session.world == world && session.table.equals(table) && session.sitesRequested)
                resetBeaverSites(session, range);
    }

    private static void syncBeaverSites(Session session, RiverSurveyTableBlockEntity table) {
        if (session.siteRange != table.selectedRange()) resetBeaverSites(session, table.selectedRange());
        // Every automatic observation increments the table revision. Only a different physical
        // selection invalidates running work; otherwise a large assessment could restart forever.
        if (!table.scanning() && session.siteObservedRevision != table.revision()) {
            long scope = table.section() == null
                    ? 0
                    : BeaverSiteSurvey.scopeFingerprint(table.section(), table.selectedRange());
            if (session.siteSurvey != null && session.siteScope != scope)
                resetBeaverSites(session, table.selectedRange());
            session.siteScope = scope;
            session.siteObservedRevision = table.revision();
        }
    }

    private static BeaverSitesPayload beaverSitesSnapshot(Session session, RiverSurveyTableBlockEntity table) {
        if (session.siteSurvey != null)
            return session.siteSurvey.snapshot(session.id, table.revision(), table.selectedRange());
        boolean waiting = table.scanning() || table.section() == null;
        boolean noWater = !waiting && table.section().water().isEmpty();
        String notice = waiting
                ? "Waiting for this table's connected river survey before assessing beaver sites."
                : noWater
                        ? "No connected freshwater has been surveyed. Restore water near the table or select another river bank."
                        : "Queued for a bounded beaver habitat assessment. Up to 24 candidate banks will be checked; the best eight are shown. Terrain stays unchanged.";
        return new BeaverSitesPayload(
                session.id,
                table.revision(),
                table.selectedRange(),
                noWater ? BeaverSitesPayload.UNAVAILABLE : BeaverSitesPayload.WAITING,
                0,
                0,
                notice,
                List.of());
    }

    private static void sendBeaverSites(ServerPlayerEntity player, Session session, RiverSurveyTableBlockEntity table) {
        if (!session.sitesRequested || !ServerPlayNetworking.canSend(player, BeaverSitesPayload.ID)) return;
        syncBeaverSites(session, table);
        ServerPlayNetworking.send(player, beaverSitesSnapshot(session, table));
        session.lastSiteSent = session.world.getTime();
        session.lastSiteRevision = table.revision();
    }

    private record SiteViewer(ServerPlayerEntity player, Session session, RiverSurveyTableBlockEntity table) {}

    private static void tickBeaverSites(ServerWorld world) {
        List<SiteViewer> viewers = new ArrayList<>();
        for (ServerPlayerEntity player : world.getPlayers()) {
            Session session = SESSIONS.get(player.getUuid());
            if (session == null || session.world != world || !session.sitesRequested) continue;
            var table = table(world, session.table);
            if (table != session.sourceTable || !canUse(player, world, session.table)) continue;
            syncBeaverSites(session, table);
            viewers.add(new SiteViewer(player, session, table));
        }
        if (viewers.isEmpty()) {
            SITE_CURSORS.remove(world);
            return;
        }
        int active = (int) viewers.stream()
                .filter(v -> v.session.siteSurvey != null && !v.session.siteSurvey.done())
                .count();
        for (SiteViewer viewer : viewers.stream()
                .sorted(Comparator.comparingLong(v -> v.session.siteQueueOrder))
                .toList()) {
            Session session = viewer.session;
            var table = viewer.table;
            if (active >= MAX_ACTIVE_SITE_JOBS) break;
            // Field tracking can start the next background river scan in the same tick that
            // accepted this one. Its already observed revision is still a valid initial scope.
            if (session.siteSurvey != null
                    || table.scanning() && session.siteObservedRevision != table.revision()
                    || table.section() == null
                    || table.section().water().isEmpty()) continue;
            session.siteSurvey = new BeaverSiteSurvey(world, viewer.player.getUuid(), table.section());
            session.siteScope = BeaverSiteSurvey.scopeFingerprint(table.section(), table.selectedRange());
            session.siteObservedRevision = table.revision();
            session.siteGeneration++;
            active++;
        }
        List<SiteViewer> jobs = viewers.stream()
                .filter(v -> v.session.siteSurvey != null && !v.session.siteSurvey.done())
                .toList();
        int budget = SITE_WORLD_BUDGET;
        int start = jobs.isEmpty() ? 0 : Math.floorMod(SITE_CURSORS.getOrDefault(world, 0), jobs.size());
        for (int n = 0; n < jobs.size() && budget > 0; n++) {
            SiteViewer viewer = jobs.get((start + n) % jobs.size());
            Session session = viewer.session;
            int used = session.siteSurvey.step(Math.min(SITE_JOB_BUDGET, budget));
            budget -= Math.max(1, used);
            if (session.siteSurvey.done()) {
                sendBeaverSites(viewer.player, session, viewer.table);
            }
        }
        SITE_CURSORS.put(world, start + 1);
        for (SiteViewer viewer : viewers) {
            Session session = viewer.session;
            long now = world.getTime();
            boolean progressing = session.siteSurvey == null || !session.siteSurvey.done();
            if (session.lastSiteRevision != viewer.table.revision()
                    || now < session.lastSiteSent
                    || now - session.lastSiteSent >= (progressing ? 20 : 200))
                sendBeaverSites(viewer.player, session, viewer.table);
        }
    }

    private static void forgetSession(UUID player) {
        Session session = SESSIONS.remove(player);
        if (session != null) {
            session.sitesRequested = false;
            session.siteSurvey = null;
        }
    }

    private static void close(ServerPlayerEntity player, Session session) {
        forgetSession(player.getUuid());
        if (ServerPlayNetworking.canSend(player, RestorationPayload.ID))
            ServerPlayNetworking.send(
                    player,
                    new RestorationPayload(
                            session.id,
                            session.table,
                            session.table,
                            50,
                            RestorationPayload.CLOSED,
                            0,
                            0,
                            0,
                            false,
                            false,
                            false,
                            false,
                            "The camera view ended. Return to the table to open it again.",
                            List.of(),
                            List.of()));
    }
}
