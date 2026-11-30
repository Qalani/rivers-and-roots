package dev.riversandroots.beaver.engineering;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.RiverSection;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

/** Read-only siting evidence must agree with what a real placed forage cache will do. */
public final class BeaverSiteSurveyGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final ChunkTicketType<UUID> FIXTURE_TICKET =
            ChunkTicketType.create("riversandroots_test_site_fixture", UUID::compareTo, 10000);

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_site_preview_placement",
            skyAccess = true,
            tickLimit = 100)
    public void suitablePreviewChangesNothingAndMatchesActualPlacedForageRecruitment(TestContext context) {
        var world = context.getWorld();
        var fixture = prepare(context, 2_600_000, true);
        var data = BeaverEngineering.state(world);
        var player = context.createMockCreativeServerPlayerInWorld();
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        UUID[] recruited = {null};
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(BeaverContent.FORAGE_BUNDLE, 3));
            NbtCompound before = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            int[] terrainBefore = terrain(world, fixture.origin());
            int animalsBefore = world.getEntitiesByClass(BeaverEntity.class, fixture.bounds(), b -> true)
                    .size();
            var forcedBefore = new HashSet<>(world.getForcedChunks());
            int ticketsBefore = BeaverPlanningChunks.activeTicketCount(world);
            var preview = finish(context, new BeaverSiteSurvey(world, player.getUuid(), fixture.section()));
            context.assertTrue(
                    preview.sites().size() == 1,
                    "One offered bank produces one sampled cache placement: "
                            + preview.snapshot(UUID.randomUUID(), 0, 100).notice() + " cache="
                            + world.getBlockState(fixture.cache()));
            var site = preview.sites().getFirst();
            context.assertTrue(
                    site.suitability() == BeaverSitesPayload.SUITABLE,
                    "The known usable natural river must receive a suitable result: " + site.reason());
            context.assertTrue(
                    site.forage().equals(fixture.cache()), "The marker names the exact supported dry placement cell");
            context.assertTrue(
                    !site.dam().isEmpty()
                            && site.work() > 0
                            && (site.poolCells() == 0
                                    ? site.pondOutline().isEmpty()
                                    : !site.pondOutline().isEmpty()),
                    "Suitability includes real dam/lodge work and accurate added-water geometry, including an existing-water-level plan");
            context.assertTrue(
                    before.equals(data.writeNbt(new NbtCompound(), world.getRegistryManager())),
                    "A preview never registers a colony, changes ownership, or writes construction history");
            context.assertTrue(
                    Arrays.equals(terrainBefore, terrain(world, fixture.origin())),
                    "A complete assessment never places or removes terrain, water, trees, dams or lodges");
            context.assertTrue(
                    world.getEntitiesByClass(BeaverEntity.class, fixture.bounds(), b -> true)
                                    .size()
                            == animalsBefore,
                    "Opening a site assessment never recruits or spawns wildlife");
            context.assertTrue(
                    player.getMainHandStack().isOf(BeaverContent.FORAGE_BUNDLE)
                            && player.getMainHandStack().getCount() == 3,
                    "Assessing a site never consumes the offered Beaver Forage Bundles");
            context.assertTrue(
                    forcedBefore.equals(new HashSet<>(world.getForcedChunks()))
                            && ticketsBefore == BeaverPlanningChunks.activeTicketCount(world),
                    "Read-only previews do not request colony terrain residency or permanent force loading");
            BlockPos reviewedEntrance =
                    BeaverForageBlockEntity.findWater(world, site.forage(), BeaverForageBlockEntity.WATER_RADIUS);
            context.assertTrue(
                    BeaverRiverSites.candidates(world, reviewedEntrance, site.forage()).stream()
                            .anyMatch(s -> s.pos().equals(site.anchor())),
                    "The preview selects a real alternative from the same finite recruitment search");

            player.refreshPositionAndAngles(
                    site.forage().getX() + 2.5,
                    site.forage().getY(),
                    site.forage().getZ() + .5,
                    90,
                    35);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(BeaverContent.FORAGE_BUNDLE));
            BlockPos support = site.forage().down();
            var placement = player.getMainHandStack()
                    .useOnBlock(new ItemUsageContext(
                            player,
                            Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(support).add(0, .5, 0), Direction.UP, support, false)));
            context.assertTrue(
                    placement.isAccepted() && world.getBlockEntity(site.forage()) instanceof BeaverForageBlockEntity,
                    "The recommended cell accepts an ordinary player forage-item placement");
            var cache = (BeaverForageBlockEntity) world.getBlockEntity(site.forage());
            BeaverRiverConditionGameTests.awaitCondition(
                    context,
                    BlockPos.fromLong(
                            cache.createNbt(world.getRegistryManager()).getLong("EntranceWater")));
            context.assertTrue(
                    cache.tryRecruit(world), "The real cache accepts the recommended site: " + cache.status());
            recruited[0] = cache.createNbt(world.getRegistryManager()).getUuid("Colony");
            var colony = data.colonies.get(recruited[0]);
            context.assertTrue(
                    colony != null && colony.forage.equals(site.forage()) && colony.entrance.equals(reviewedEntrance),
                    "Real recruitment retains the reviewed forage and connected entrance before choosing its final alternative");
            BeaverSettlementPlanner planner = new BeaverSettlementPlanner(world, colony);
            for (int n = 0; n < 20000 && !planner.done(); n++) planner.step(64);
            context.assertTrue(
                    planner.done() && !planner.failed() && colony.phase == BeaverEngineeringState.Phase.BUILDING,
                    "The real recruited colony reaches a valid build plan at the recommended site: "
                            + planner.reason());
            context.assertTrue(
                    colony.anchor.equals(site.anchor())
                            && colony.lodge.equals(site.lodge())
                            && colony.work.size() == site.work(),
                    "The actual colony retains the previewed lodge position and construction work count");
            Set<Long> actualDam = new HashSet<>(colony.dam), shownDam = new HashSet<>();
            for (BlockPos p : site.dam()) shownDam.add(p.asLong());
            context.assertTrue(
                    actualDam.containsAll(shownDam)
                            && shownDam.size() == Math.min(BeaverSitesPayload.MAX_DAM, actualDam.size()),
                    "Every displayed dam position is real construction work, with the complete small dam retained");
            Set<Long> actualFill = new HashSet<>(colony.fill), actualPoolColumns = new HashSet<>();
            for (long value : actualFill) {
                BlockPos p = BlockPos.fromLong(value);
                actualPoolColumns.add(ChunkPos.toLong(p.getX(), p.getZ()));
            }
            context.assertTrue(
                    actualPoolColumns.size() == site.poolCells()
                            && site.pondOutline().stream().allMatch(p -> actualFill.contains(p.asLong())),
                    "The shown pool area and every outline block agree with the actual recruited colony's bounded fill plan");
            context.assertTrue(
                    colony.work.stream()
                            .noneMatch(w -> w.pos().getX() == site.forage().getX()
                                    && w.pos().getZ() == site.forage().getZ()),
                    "Neither preview nor actual plan builds through the recommended cache column");
            System.out.println("RR_BEAVER_SITE_PLACEMENT_MATCH cache="
                    + site.forage().toShortString() + " anchor=" + site.anchor().toShortString()
                    + " lodge=" + site.lodge().toShortString() + " upstream=" + colony.upstream
                    + " previewBlocksUnchanged=true previewStateUnchanged=true"
                    + " work=" + colony.work.size() + " pool=" + site.poolCells());
            context.complete();
        } finally {
            if (recruited[0] != null) {
                UUID id = recruited[0];
                world.getEntitiesByClass(BeaverEntity.class, fixture.bounds(), b -> id.equals(b.colonyId()))
                        .forEach(BeaverEntity::discard);
                data.colonies.remove(id);
            }
            data.playerPlaced.remove(fixture.cache().asLong());
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
            player.networkHandler.disconnect(Text.literal("Beaver site placement fixture complete"));
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_site_preview_constraints",
            skyAccess = true,
            tickLimit = 100)
    public void healthyTreelessBanksQualifyButProtectedConstructionAndBlockedArrivalsStillDoNot(TestContext context) {
        var world = context.getWorld();
        var fixture = prepare(context, 2_800_000, false);
        var data = BeaverEngineering.state(world);
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        Set<Long> protectedCells = new HashSet<>();
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            var bare = finish(context, new BeaverSiteSurvey(world, UUID.randomUUID(), fixture.section()));
            context.assertTrue(
                    bare.sites().size() == 1,
                    "The healthy treeless bank receives an explained assessment: "
                            + bare.snapshot(UUID.randomUUID(), 0, 100).notice() + " cache="
                            + world.getBlockState(fixture.cache()));
            var site = bare.sites().getFirst();
            context.assertTrue(
                    site.suitability() == BeaverSitesPayload.SUITABLE
                            && site.reason().contains("/100"),
                    "Good river condition is sufficient for attraction without a separate nearby-tree gate: "
                            + site.reason());
            // Protect every possible dam column, rather than one first choice: alternatives
            // should normally route around a single obstruction.
            for (var cell : fixture.section().water())
                for (int y = -2; y <= 6; y++) {
                    long key = cell.pos().up(y).asLong();
                    if (data.playerPlaced.add(key)) protectedCells.add(key);
                }
            var blocked = finish(context, new BeaverSiteSurvey(world, UUID.randomUUID(), fixture.section()));
            context.assertTrue(
                    blocked.sites().size() == 1
                            && blocked.sites().getFirst().suitability() == BeaverSitesPayload.UNSUITABLE,
                    "A protected channel cannot receive a green construction recommendation: " + blocked.sites());
            context.assertTrue(
                    protectedCells.stream().allMatch(data.playerPlaced::contains),
                    "The preview never removes ownership to force a usable answer");
            data.playerPlaced.removeAll(protectedCells);
            protectedCells.clear();
            BlockPos water =
                    BeaverForageBlockEntity.findWater(world, fixture.cache(), BeaverForageBlockEntity.WATER_RADIUS);
            for (BlockPos p : BlockPos.iterate(water.add(-4, 0, -4), water.add(4, 0, 4)))
                if (world.getBlockState(p).isOf(Blocks.WATER)
                        && world.getBlockState(p.up()).isAir())
                    world.setBlockState(p.up(), Blocks.LILY_PAD.getDefaultState(), FLAGS);
            context.assertFalse(
                    BeaverForageBlockEntity.hasRecruitmentEntrance(world, water, List.of()),
                    "The complete nearby water entrance is actually blocked at the beaver body's height");
            var covered = finish(context, new BeaverSiteSurvey(world, UUID.randomUUID(), fixture.section()));
            context.assertTrue(
                    covered.sites().size() == 1
                            && covered.sites().getFirst().suitability() == BeaverSitesPayload.UNSUITABLE
                            && covered.sites().getFirst().reason().toLowerCase().contains("entrance"),
                    "Good river condition still requires one collision-free arrival cell: " + covered.sites());
            world.setBlockState(water.up(), Blocks.AIR.getDefaultState(), FLAGS);
            var opened = finish(context, new BeaverSiteSurvey(world, UUID.randomUUID(), fixture.section()));
            context.assertTrue(
                    opened.sites().getFirst().suitability() == BeaverSitesPayload.SUITABLE,
                    "A single real arrival opening is enough; random failed attempts cannot veto it");
            boolean griefing = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
            try {
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
                var paused = finish(context, new BeaverSiteSurvey(world, UUID.randomUUID(), fixture.section()));
                context.assertTrue(
                        paused.sites().stream().noneMatch(s -> s.suitability() == BeaverSitesPayload.SUITABLE),
                        "Disabled autonomous editing cannot yield a green settlement recommendation");
            } finally {
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(griefing, world.getServer());
            }
            context.complete();
        } finally {
            data.playerPlaced.removeAll(protectedCells);
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_site_connected_scope",
            skyAccess = true,
            tickLimit = 100)
    public void closerDisconnectedWaterDoesNotVetoTheSelectedHealthyRiver(TestContext context) {
        var world = context.getWorld();
        var fixture = prepare(context, 3_000_000, true);
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        UUID owner = UUID.randomUUID();
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            BlockPos otherPool = fixture.origin().add(52, 4, 56);
            world.setBlockState(otherPool.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            for (Direction direction : Direction.Type.HORIZONTAL)
                for (int dy = -1; dy <= 0; dy++)
                    world.setBlockState(otherPool.offset(direction).up(dy), Blocks.DIRT.getDefaultState(), FLAGS);
            world.setBlockState(otherPool, Blocks.WATER.getDefaultState(), FLAGS);
            for (int dy = 1; dy <= 8; dy++) world.setBlockState(otherPool.up(dy), Blocks.AIR.getDefaultState(), FLAGS);
            BlockPos nearest =
                    BeaverForageBlockEntity.findWater(world, fixture.cache(), BeaverForageBlockEntity.WATER_RADIUS);
            context.assertTrue(
                    otherPool.equals(nearest), "The unrelated puddle really is closer than the selected river");
            Set<Long> connected = new HashSet<>();
            for (var cell : fixture.section().water())
                connected.add(ChunkPos.toLong(cell.pos().getX(), cell.pos().getZ()));
            BlockPos reviewed = BeaverForageBlockEntity.findWater(
                    world, fixture.cache(), BeaverForageBlockEntity.WATER_RADIUS, connected);
            context.assertTrue(
                    reviewed != null && !reviewed.equals(otherPool),
                    "The selected reach supplies its own accessible entrance");
            var preview = finish(context, new BeaverSiteSurvey(world, owner, fixture.section()));
            context.assertTrue(
                    preview.sites().size() == 1
                            && preview.sites().getFirst().suitability() == BeaverSitesPayload.SUITABLE,
                    "A nearby puddle cannot turn an otherwise Good connected river into an outside-reach rejection: "
                            + preview.sites());
            world.setBlockState(fixture.cache(), BeaverContent.FORAGE_CACHE.getDefaultState(), FLAGS);
            var cache = (BeaverForageBlockEntity) world.getBlockEntity(fixture.cache());
            cache.setOwner(owner);
            cache.status();
            context.assertTrue(
                    BlockPos.fromLong(
                                    cache.createNbt(world.getRegistryManager()).getLong("EntranceWater"))
                            .equals(reviewed),
                    "Actual placement inherits the precise reviewed connected entrance instead of the nearest disconnected puddle");
            world.setBlockState(fixture.cache(), Blocks.AIR.getDefaultState(), FLAGS);
            context.complete();
        } finally {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_site_unloaded_preview",
            skyAccess = true,
            tickLimit = 500)
    public void missingConnectedRiverEvidenceStaysUnexploredWithoutLoadingItsChunks(TestContext context) {
        var world = context.getWorld();
        var fixture = prepare(context, 3_200_000, true);
        ChunkPos retained = new ChunkPos(fixture.cache()),
                outer = new ChunkPos(fixture.origin().add(48, 2, 104));
        boolean alreadyForced = world.getForcedChunks().contains(retained.toLong());
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
        world.setChunkForced(retained.x, retained.z, true);
        world.getChunkManager().save(false);
        long prepared = world.getTime();
        long[] assessedAt = {-1};
        boolean[] finished = {false};
        Runnable cleanup = () -> {
            if (finished[0]) return;
            finished[0] = true;
            if (!alreadyForced) world.setChunkForced(retained.x, retained.z, false);
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        };
        context.runAtEveryTick(() -> {
            if (finished[0]) return;
            try {
                if (assessedAt[0] < 0) {
                    if (world.getTime() - prepared < 100
                            || world.getChunkManager().getWorldChunk(outer.x, outer.z) != null) {
                        context.assertTrue(
                                world.getTime() - prepared < 400,
                                "The connected river edge must actually unload after temporary preparation tickets expire");
                        return;
                    }
                    var before = BeaverEngineering.state(world).writeNbt(new NbtCompound(), world.getRegistryManager());
                    var preview = finish(context, new BeaverSiteSurvey(world, UUID.randomUUID(), fixture.section()));
                    context.assertTrue(
                            preview.sites().size() == 1
                                    && preview.sites().getFirst().suitability() == BeaverSitesPayload.UNEXPLORED,
                            "Missing connected river evidence is unexplored, never approved or condemned: "
                                    + preview.snapshot(UUID.randomUUID(), 0, 100)
                                            .notice());
                    context.assertTrue(
                            before.equals(BeaverEngineering.state(world)
                                    .writeNbt(new NbtCompound(), world.getRegistryManager())),
                            "Missing terrain does not create a colony record or mutate existing engineering state");
                    context.assertTrue(
                            world.getChunkManager().getWorldChunk(outer.x, outer.z) == null,
                            "The preview does not synchronously retrieve the missing connected river edge");
                    assessedAt[0] = world.getTime();
                }
                if (world.getTime() - assessedAt[0] < 40) return;
                context.assertTrue(
                        world.getChunkManager().getWorldChunk(outer.x, outer.z) == null
                                && !world.getForcedChunks().contains(outer.toLong()),
                        "The preview never asynchronously loads or permanently forces its unknown outer chunk");
                System.out.println("RR_BEAVER_SITE_UNEXPLORED outer=" + outer + " absentBeforeAndAfter=true");
                cleanup.run();
                context.complete();
            } catch (RuntimeException | Error failure) {
                cleanup.run();
                throw failure;
            }
        });
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_site_session_lifecycle",
            skyAccess = true,
            tickLimit = 4600)
    public void authorizedSurveySurvivesAutomaticRevisionsUntilExplicitRefreshResizeReachChangeOrClose(
            TestContext context) {
        var world = context.getWorld();
        var fixture = prepare(context, 3_400_000, true, true);
        BlockPos pos = fixture.origin().add(60, 5, 56);
        ChunkPos tableChunk = new ChunkPos(pos);
        boolean wasForced = world.getForcedChunks().contains(tableChunk.toLong());
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        int originalRescan = RiversAndRoots.CONFIG.restorationRescanTicks;
        UUID residency = UUID.randomUUID();
        Set<ChunkPos> retained = new HashSet<>();
        // Fixture-only FULL residency keeps observations comparable through real server ticks.
        // The production preview is still forbidden from loading or pinning any missing terrain.
        for (int x = (fixture.origin().getX() - 32) >> 4; x <= (fixture.origin().getX() + 128) >> 4; x++)
            for (int z = (fixture.origin().getZ() - 48) >> 4;
                    z <= (fixture.origin().getZ() + 144) >> 4;
                    z++) {
                ChunkPos chunk = new ChunkPos(x, z);
                retained.add(chunk);
                world.getChunkManager().addTicket(FIXTURE_TICKET, chunk, 0, residency);
                world.getChunk(x, z);
            }
        world.setChunkForced(tableChunk.x, tableChunk.z, true);
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), FLAGS);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        player.setNoGravity(true);
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
        ServerNetworkingImpl.getAddon(player.networkHandler)
                .handle(new RegistrationPayload(
                        RegistrationPayload.REGISTER, List.of(RestorationPayload.ID.id(), BeaverSitesPayload.ID.id())));
        boolean[] finished = {false};
        Runnable cleanup = () -> {
            if (finished[0]) return;
            finished[0] = true;
            player.networkHandler.disconnect(Text.literal("Beaver site session fixture complete"));
            for (ChunkPos chunk : retained) world.getChunkManager().removeTicket(FIXTURE_TICKET, chunk, 0, residency);
            if (!wasForced) world.setChunkForced(tableChunk.x, tableChunk.z, false);
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
            RiversAndRoots.CONFIG.restorationRescanTicks = originalRescan;
        };
        UUID session;
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            RiversAndRoots.CONFIG.restorationRescanTicks = 200;
            session = RestorationManager.open(player, pos);
            context.assertTrue(session != null, "The real server opens the negotiated live survey session");
            context.assertTrue(
                    RestorationManager.beaverSitesView(player) == null,
                    "An unopened beaver tab creates no hidden assessment");
            RestorationManager.handleAction(
                    player,
                    new RestorationActionPayload(
                            UUID.randomUUID(), pos, RestorationActionPayload.REQUEST_BEAVER_SITES));
            RestorationManager.handleAction(
                    player,
                    new RestorationActionPayload(session, pos.east(), RestorationActionPayload.REQUEST_BEAVER_SITES));
            context.assertTrue(
                    RestorationManager.beaverSitesView(player) == null
                            && RestorationManager.beaverSitesGeneration(player) == 0,
                    "A forged token or another table position cannot start an assessment");
            RestorationManager.handleAction(
                    player, new RestorationActionPayload(session, pos, RestorationActionPayload.SET_RANGE, 100, ""));
            RestorationManager.handleAction(
                    player,
                    new RestorationActionPayload(
                            session, pos, RestorationActionPayload.TRACK, 0, RestorationManager.EXPLORATION_KEY));
            context.assertTrue(
                    RestorationManager.EXPLORATION_KEY.equals(RestorationManager.trackedTaskKey(player)),
                    "Ordinary field tracking can request background scans while the live beaver tab is assessing the same reach");
            RestorationManager.handleAction(
                    player, new RestorationActionPayload(session, pos, RestorationActionPayload.REQUEST_BEAVER_SITES));
            var waiting = RestorationManager.beaverSitesView(player);
            context.assertTrue(
                    waiting != null
                            && waiting.status() == BeaverSitesPayload.WAITING
                            && waiting.range() == 100
                            && waiting.sites().isEmpty(),
                    "A valid request waits for the chosen connected reach, with no stale recommendations");
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
        long began = world.getTime();
        long[] generation = {0}, baseRevision = {0}, lastRevision = {0}, completeAt = {-1}, actionAt = {-1};
        long[] refreshedGeneration = {0}, resizedGeneration = {0};
        int[] stage = {0}, automaticRevisions = {0}, runningRevisions = {0};
        @SuppressWarnings("unchecked")
        Set<Long>[] waterFootprint = new Set[] {Set.of()}, bankFootprint = new Set[] {Set.of()};
        @SuppressWarnings("unchecked")
        List<BeaverSitesPayload.Site>[] completedSites = new List[] {List.of()};
        BlockPos changedWater = fixture.origin().add(50, 2, 57);
        context.runAtEveryTick(() -> {
            if (finished[0]) return;
            try {
                var view = RestorationManager.beaverSitesView(player);
                long now = world.getTime();
                context.assertTrue(
                        view != null && view.session().equals(session) && view.revision() == table.revision(),
                        "Every live progress snapshot belongs to the authorized session and current table revision");
                long current = RestorationManager.beaverSitesGeneration(player);
                if (stage[0] == 0) {
                    if (current == 0) return;
                    context.assertTrue(
                            view.status() == BeaverSitesPayload.SCANNING && view.range() == 100,
                            "The manager starts a real incremental assessment");
                    generation[0] = current;
                    baseRevision[0] = lastRevision[0] = table.revision();
                    waterFootprint[0] = waterPositions(table.section());
                    bankFootprint[0] = bankPositions(table.section());
                    stage[0] = 1;
                }
                if (stage[0] == 1) {
                    context.assertTrue(
                            current == generation[0],
                            "Automatic observations must not discard the running or completed assessment: original="
                                    + generation[0] + ", current=" + current);
                    if (table.revision() != lastRevision[0]) {
                        context.assertTrue(
                                waterFootprint[0].equals(waterPositions(table.section()))
                                        && bankFootprint[0].equals(bankPositions(table.section())),
                                "The automatic-rescan regression fixture must retain exactly the same physical reach");
                        automaticRevisions[0]++;
                        if (view.status() == BeaverSitesPayload.SCANNING) runningRevisions[0]++;
                        lastRevision[0] = table.revision();
                    }
                    if (view.status() != BeaverSitesPayload.COMPLETE || automaticRevisions[0] < 2) return;
                    context.assertTrue(
                            runningRevisions[0] > 0
                                    && view.total() > 1
                                    && view.checked() <= view.total()
                                    && (view.checked() == view.total()
                                            || view.sites().stream()
                                                            .filter(site ->
                                                                    site.suitability() == BeaverSitesPayload.SUITABLE)
                                                            .count()
                                                    >= 4),
                            "At least one automatic observation overlaps a running multi-site assessment before finite completion");
                    completeAt[0] = now;
                    completedSites[0] = view.sites();
                    stage[0] = 2;
                }
                if (stage[0] == 2) {
                    context.assertTrue(
                            current == generation[0]
                                    && view.status() == BeaverSitesPayload.COMPLETE
                                    && view.sites().equals(completedSites[0]),
                            "Completed recommendations remain stable through unchanged automatic observations, including past 600 ticks");
                    if (now - completeAt[0] < 640) return;
                    context.assertTrue(
                            table.revision() > lastRevision[0],
                            "Completed results must also span further actual automatic scans");
                    System.out.println("RR_BEAVER_SITE_AUTOMATIC_STABLE generation=" + generation[0] + " firstRevision="
                            + baseRevision[0]
                            + " currentRevision=" + table.revision() + " automaticRevisions=" + automaticRevisions[0]
                            + " whileRunning=" + runningRevisions[0]
                            + " stableAfterCompletion=" + (now - completeAt[0]) + " checked=" + view.checked() + "/"
                            + view.total());
                    RestorationManager.handleAction(
                            player, new RestorationActionPayload(session, pos, RestorationActionPayload.REFRESH));
                    context.assertTrue(
                            RestorationManager.beaverSitesGeneration(player) == 0
                                    && RestorationManager.beaverSitesView(player)
                                            .sites()
                                            .isEmpty(),
                            "Explicit Refresh cancels the previous job and removes all old site geometry immediately");
                    actionAt[0] = now;
                    stage[0] = 3;
                    return;
                }
                if (stage[0] == 3) {
                    if (current == 0 || now - actionAt[0] < 21) return;
                    context.assertTrue(
                            current > generation[0],
                            "A refreshed connected survey creates one fresh assessment generation");
                    refreshedGeneration[0] = current;
                    RestorationManager.handleAction(
                            player,
                            new RestorationActionPayload(session, pos, RestorationActionPayload.SET_RANGE, 175, ""));
                    var resized = RestorationManager.beaverSitesView(player);
                    context.assertTrue(
                            table.selectedRange() == 175
                                    && RestorationManager.beaverSitesGeneration(player) == 0
                                    && resized.range() == 175
                                    && resized.sites().isEmpty(),
                            "Changing the project size discards the old scope before any new markers can be shown");
                    stage[0] = 4;
                    return;
                }
                if (stage[0] == 4) {
                    if (current == 0) return;
                    context.assertTrue(
                            current > refreshedGeneration[0] && view.range() == 175,
                            "The resized project receives its own fresh assessment");
                    resizedGeneration[0] = current;
                    context.assertTrue(
                            table.section().water().stream()
                                    .anyMatch(c -> c.pos().equals(changedWater)),
                            "The next edit removes an actually surveyed water column");
                    world.setBlockState(changedWater, Blocks.DIRT.getDefaultState(), FLAGS);
                    actionAt[0] = now;
                    stage[0] = 5;
                    return;
                }
                if (stage[0] == 5) {
                    if (current == resizedGeneration[0] || current == 0) {
                        context.assertTrue(
                                now - actionAt[0] < 700,
                                "A changed connected footprint must invalidate the old recommendations on the next routine scan");
                        return;
                    }
                    context.assertTrue(
                            current > resizedGeneration[0]
                                    && table.section().water().stream()
                                            .noneMatch(c -> c.pos().equals(changedWater)),
                            "A physical reach change starts a new generation even when the selected project size stays the same");
                    RestorationManager.handleAction(
                            player, new RestorationActionPayload(session, pos, RestorationActionPayload.CLOSE));
                    RestorationManager.handleAction(
                            player,
                            new RestorationActionPayload(session, pos, RestorationActionPayload.REQUEST_BEAVER_SITES));
                    context.assertTrue(
                            RestorationManager.beaverSitesView(player) == null
                                    && RestorationManager.beaverSitesGeneration(player) == 0,
                            "Closing the camera cancels the job and an old session cannot restart it");
                    UUID replacement = RestorationManager.open(player, pos);
                    context.assertTrue(
                            replacement != null && !replacement.equals(session),
                            "Reopening issues a fresh live session");
                    RestorationManager.handleAction(
                            player,
                            new RestorationActionPayload(session, pos, RestorationActionPayload.REQUEST_BEAVER_SITES));
                    context.assertTrue(
                            RestorationManager.beaverSitesView(player) == null,
                            "The prior token cannot authorize the reopened camera");
                    RestorationManager.handleAction(
                            player,
                            new RestorationActionPayload(
                                    replacement, pos, RestorationActionPayload.REQUEST_BEAVER_SITES));
                    world.setBlockState(pos, Blocks.AIR.getDefaultState(), FLAGS);
                    world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), FLAGS);
                    context.assertTrue(
                            RestorationManager.beaverSitesView(player) == null,
                            "Replacing a table at the same coordinates cannot inherit the removed table's session or recommendations");
                    System.out.println("RR_BEAVER_SITE_SESSION_SUCCESS elapsed=" + (now - began)
                            + " preservedGeneration=" + generation[0]
                            + " automaticRevisions=" + automaticRevisions[0] + " refreshedGeneration="
                            + refreshedGeneration[0]
                            + " resizedGeneration=" + resizedGeneration[0] + " changedReachGeneration=" + current
                            + " closedAndReplaced=true");
                    cleanup.run();
                    context.complete();
                }
            } catch (RuntimeException | Error failure) {
                cleanup.run();
                throw failure;
            }
        });
        context.runAtTick(4500, () -> {
            if (finished[0]) return;
            cleanup.run();
            context.assertTrue(
                    false,
                    "The actual survey lifecycle must finish within bounded real ticks; stage=" + stage[0]
                            + ", generation=" + generation[0]);
        });
    }

    private static Set<Long> waterPositions(RiverSection section) {
        Set<Long> positions = new HashSet<>();
        for (var c : section.water()) positions.add(c.pos().asLong());
        return Set.copyOf(positions);
    }

    private static Set<Long> bankPositions(RiverSection section) {
        Set<Long> positions = new HashSet<>();
        for (var c : section.banks()) positions.add(c.pos().asLong());
        return Set.copyOf(positions);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_site_payload")
    public void sitePayloadRoundTripsEveryOutcomeAndRejectsUnboundedOrInvalidWireData(TestContext context) {
        var world = context.getWorld();
        var buffer = new RegistryByteBuf(Unpooled.buffer(), world.getRegistryManager());
        UUID session = UUID.randomUUID();
        BlockPos forage = new BlockPos(-300, 74, 2048),
                anchor = forage.north(10).down(3);
        var outline = new ArrayList<BlockPos>();
        var dam = new ArrayList<BlockPos>();
        var earthwork = new ArrayList<BlockPos>();
        for (int n = 0; n < BeaverSitesPayload.MAX_OUTLINE; n++) outline.add(anchor.add(n % 32, 1, n / 32));
        for (int n = 0; n < BeaverSitesPayload.MAX_DAM; n++) dam.add(anchor.add(n % 16, n / 16, 0));
        for (int n = 0; n < BeaverSitesPayload.MAX_WORK_OUTLINE; n++) earthwork.add(anchor.add(n % 16, 2, n / 16));
        var sites = new ArrayList<BeaverSitesPayload.Site>();
        for (int outcome = BeaverSitesPayload.SUITABLE; outcome <= BeaverSitesPayload.UNEXPLORED; outcome++)
            sites.add(new BeaverSitesPayload.Site(
                    forage.east(outcome * 20),
                    anchor.east(outcome * 20),
                    anchor.north(15).east(8),
                    outcome,
                    640,
                    160,
                    "A bounded, session-scoped field assessment",
                    outline,
                    dam,
                    120,
                    8,
                    9,
                    earthwork));
        try {
            var payload = new BeaverSitesPayload(
                    session,
                    Long.MAX_VALUE - 1,
                    300,
                    BeaverSitesPayload.COMPLETE,
                    4,
                    BeaverSitesPayload.MAX_ASSESSED,
                    "Four outcomes with their exact forage, dam, pool and lodge locations",
                    sites);
            BeaverSitesPayload.CODEC.encode(buffer, payload);
            context.assertTrue(
                    BeaverSitesPayload.CODEC.decode(buffer).equals(payload),
                    "All four outcomes retain their live session, partial completed search, exact earthwork counts and maximum permitted geometry");
            context.assertTrue(!buffer.isReadable(), "The round trip consumes the complete encoded payload");
            buffer.clear();
            var waiting = new BeaverSitesPayload(
                    session, 12, 50, BeaverSitesPayload.WAITING, 0, 0, "Following connected water", List.of());
            BeaverSitesPayload.CODEC.encode(buffer, waiting);
            context.assertTrue(
                    BeaverSitesPayload.CODEC.decode(buffer).equals(waiting),
                    "A waiting result safely carries no stale or fabricated site geometry");
        } finally {
            buffer.release();
        }

        for (int invalid : new int[] {-1, BeaverSitesPayload.MAX_SITES + 1})
            rejects(
                    context,
                    world,
                    b -> {
                        header(b, session, 0, 0);
                        b.writeVarInt(invalid);
                    },
                    "Unbounded or negative site count");
        for (int invalid : new int[] {-1, BeaverSitesPayload.MAX_OUTLINE + 1})
            rejects(
                    context,
                    world,
                    b -> {
                        header(b, session, 1, 1);
                        b.writeVarInt(1);
                        siteHeader(b, forage);
                        b.writeVarInt(invalid);
                    },
                    "Unbounded or negative pond outline count");
        for (int invalid : new int[] {-1, BeaverSitesPayload.MAX_DAM + 1})
            rejects(
                    context,
                    world,
                    b -> {
                        header(b, session, 1, 1);
                        b.writeVarInt(1);
                        siteHeader(b, forage);
                        b.writeVarInt(0);
                        b.writeVarInt(invalid);
                    },
                    "Unbounded or negative dam count");
        for (int invalid : new int[] {-1, BeaverSitesPayload.MAX_WORK_OUTLINE + 1})
            rejects(
                    context,
                    world,
                    b -> {
                        header(b, session, 1, 1);
                        b.writeVarInt(1);
                        siteHeader(b, forage);
                        b.writeVarInt(0);
                        b.writeVarInt(0);
                        b.writeVarInt(120);
                        b.writeVarInt(8);
                        b.writeVarInt(9);
                        b.writeVarInt(invalid);
                    },
                    "Unbounded or negative earthwork outline count");
        rejects(
                context,
                world,
                b -> {
                    header(b, session, BeaverSitesPayload.MAX_ASSESSED + 1, BeaverSitesPayload.MAX_ASSESSED + 1);
                    b.writeVarInt(0);
                },
                "Assessment count beyond the larger bounded search allowance");
        rejects(
                context,
                world,
                b -> {
                    header(b, session, 2, 1);
                    b.writeVarInt(0);
                },
                "Progress beyond the sampled candidate total");
        rejects(
                context,
                world,
                b -> {
                    b.writeUuid(session);
                    b.writeLong(1);
                    b.writeVarInt(50);
                    b.writeByte(4);
                },
                "Unknown assessment status");
        rejects(
                context,
                world,
                b -> {
                    header(b, session, 1, 1);
                    b.writeVarInt(1);
                    b.writeBlockPos(forage);
                    b.writeBlockPos(anchor);
                    b.writeBlockPos(anchor.north());
                    b.writeByte(4);
                },
                "Unknown site suitability status");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_adaptive_preview_parity",
            skyAccess = true,
            tickLimit = 100)
    public void anEngineerableBankPreviewIncludesRealEarthworksAndMatchesPlacedForagePlanning(TestContext context) {
        var world = context.getWorld();
        var fixture = prepare(context, 4_600_000, false);
        var data = BeaverEngineering.state(world);
        for (int x = -8; x <= 104; x++)
            for (int z = -8; z <= 104; z++)
                if (!bayWater(x, z))
                    for (int y = 1; y <= 10; y++)
                        world.setBlockState(
                                fixture.origin().add(x, y, z),
                                (y <= 4 ? Blocks.DIRT : Blocks.AIR).getDefaultState(),
                                FLAGS);
        naturalTrees(world, fixture.origin());
        BeaverRiverConditionGameTests.restoreReach(context, fixture.section().seed());
        world.setBlockState(fixture.cache(), Blocks.AIR.getDefaultState(), FLAGS);
        BeaverRiverCondition.invalidate(world, fixture.cache());
        var player = context.createMockCreativeServerPlayerInWorld();
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(BeaverContent.FORAGE_BUNDLE, 3));
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        UUID[] recruited = {null};
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            NbtCompound before = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            int[] blocks = terrain(world, fixture.origin());
            var survey = finish(context, new BeaverSiteSurvey(world, player.getUuid(), fixture.section()));
            context.assertTrue(
                    survey.sites().size() == 1,
                    "The single offered imperfect bank receives an explicit result: "
                            + survey.snapshot(UUID.randomUUID(), 0, 100).notice() + " cache="
                            + world.getBlockState(fixture.cache()));
            var site = survey.sites().getFirst();
            context.assertTrue(
                    site.suitability() == BeaverSitesPayload.SUITABLE
                            && site.earthworks() > 0
                            && !site.workOutline().isEmpty(),
                    "A green engineerable site must include actual earthworks and visible work targets: "
                            + site.reason());
            context.assertTrue(
                    before.equals(data.writeNbt(new NbtCompound(), world.getRegistryManager()))
                            && Arrays.equals(blocks, terrain(world, fixture.origin()))
                            && player.getMainHandStack().getCount() == 3,
                    "Adaptive preview is still read-only: it consumes no forage, registers no colony, and cuts no terrain");
            player.refreshPositionAndAngles(
                    site.forage().getX() + 2.5,
                    site.forage().getY(),
                    site.forage().getZ() + .5,
                    90,
                    35);
            BlockPos support = site.forage().down();
            var placed = player.getMainHandStack()
                    .useOnBlock(new ItemUsageContext(
                            player,
                            Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(support).add(0, .5, 0), Direction.UP, support, false)));
            context.assertTrue(
                    placed.isAccepted() && world.getBlockEntity(site.forage()) instanceof BeaverForageBlockEntity,
                    "The same exact forage marker remains a real supported player placement");
            var cache = (BeaverForageBlockEntity) world.getBlockEntity(site.forage());
            BeaverRiverConditionGameTests.awaitCondition(
                    context,
                    BlockPos.fromLong(
                            cache.createNbt(world.getRegistryManager()).getLong("EntranceWater")));
            context.assertTrue(
                    cache.tryRecruit(world),
                    "The adaptive recommendation admits actual recruitment: " + cache.status());
            recruited[0] = cache.createNbt(world.getRegistryManager()).getUuid("Colony");
            var colony = data.colonies.get(recruited[0]);
            var planner = new BeaverSettlementPlanner(world, colony);
            for (int n = 0; n < 20000 && !planner.done(); n++) planner.step(37);
            context.assertTrue(
                    planner.done()
                            && !planner.failed()
                            && colony.anchor.equals(site.anchor())
                            && colony.lodge.equals(site.lodge()),
                    "The real placed cache retains the previewed anchor and newly engineered lodge: "
                            + planner.reason());
            int banks = 0, clears = 0, cuts = 0;
            Set<BlockPos> workPositions = new HashSet<>();
            for (var work : colony.work) {
                workPositions.add(work.pos());
                if (work.kind() == BeaverEngineering.WorkKind.EXCAVATE) cuts++;
                else if (work.kind() == BeaverEngineering.WorkKind.BANK) {
                    if (work.state().isAir()) clears++;
                    else banks++;
                }
            }
            context.assertTrue(
                    site.bankWork() == banks
                            && site.clearWork() == clears
                            && site.excavateWork() == cuts
                            && site.work() == colony.work.size(),
                    "The survey's separate bank, vegetation and excavation counts match the actual construction queue");
            context.assertTrue(
                    workPositions.containsAll(site.workOutline()),
                    "Every highlighted earthwork position belongs to the real planned work");
            System.out.println("RR_ADAPTIVE_PREVIEW_MATCH cuts=" + cuts + " banks=" + banks + " clears=" + clears
                    + " work=" + colony.work.size() + " markers="
                    + site.workOutline().size() + " readOnly=true placedCacheParity=true");
            context.complete();
        } finally {
            if (recruited[0] != null) {
                UUID id = recruited[0];
                world.getEntitiesByClass(BeaverEntity.class, fixture.bounds(), b -> id.equals(b.colonyId()))
                        .forEach(BeaverEntity::discard);
                data.colonies.remove(id);
            }
            data.playerPlaced.remove(fixture.cache().asLong());
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
            player.networkHandler.disconnect(Text.literal("Adaptive preview fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_adaptive_candidate_coverage")
    public void samplingRetainsLaterLoadedBanksAcrossTheWholeReachIndependentlyOfObservationOrder(TestContext context) {
        BlockPos seed = new BlockPos(0, 64, 0);
        List<BlockPos> offers = new ArrayList<>();
        for (int x = -280; x <= 280; x += 8)
            for (int z = -280; z <= 280; z += 8) if (x * x + z * z <= 300 * 300) offers.add(new BlockPos(x, 65, z));
        var forward = new BeaverSiteCandidates(seed);
        var reversed = new BeaverSiteCandidates(seed);
        for (BlockPos p : offers) forward.offer(p, true, true, false);
        for (int n = offers.size() - 1; n >= 0; n--) reversed.offer(offers.get(n), true, true, false);
        List<BlockPos> ready = List.of(
                new BlockPos(-240, 65, -48),
                new BlockPos(-176, 65, 176),
                new BlockPos(-80, 65, -216),
                new BlockPos(0, 65, 240),
                new BlockPos(64, 65, 176),
                new BlockPos(144, 65, -144),
                new BlockPos(224, 65, 80),
                new BlockPos(280, 65, 0));
        for (BlockPos p : ready) forward.offer(p, false, true, true);
        for (int n = ready.size() - 1; n >= 0; n--) reversed.offer(ready.get(n), false, true, true);
        context.assertTrue(
                forward.size() == BeaverSiteCandidates.MAX_REPRESENTATIVES && reversed.size() == forward.size(),
                "Thousands of observed banks keep a fixed representative-memory ceiling");
        var choices = forward.select(BeaverSitesPayload.MAX_ASSESSED);
        context.assertTrue(
                choices.equals(reversed.select(BeaverSitesPayload.MAX_ASSESSED)),
                "Observation order cannot hide late river sectors behind the first retained prefix");
        context.assertTrue(
                choices.size() == BeaverSitesPayload.MAX_ASSESSED
                        && new HashSet<>(choices.subList(0, ready.size())).equals(new HashSet<>(ready)),
                "Every fully assessable late bank outranks distant or partly unloaded alternatives, even when those have more recorded trees");
        for (int a = 0; a < choices.size(); a++)
            for (int b = a + 1; b < choices.size(); b++) {
                long dx = (long) choices.get(a).getX() - choices.get(b).getX(),
                        dz = (long) choices.get(a).getZ() - choices.get(b).getZ();
                context.assertTrue(
                        dx * dx + dz * dz >= BeaverSiteCandidates.MIN_SPACING * BeaverSiteCandidates.MIN_SPACING,
                        "The expanded search checks distinct bank positions rather than adjacent duplicate markers");
            }
        context.assertTrue(
                choices.stream().anyMatch(p -> p.getX() < -200)
                        && choices.stream().anyMatch(p -> p.getX() > 200)
                        && choices.stream().anyMatch(p -> p.getZ() < -200)
                        && choices.stream().anyMatch(p -> p.getZ() > 200),
                "The selected candidates span the measured large reach in every direction");
        System.out.println("RR_ADAPTIVE_CANDIDATES_SUCCESS observations=" + offers.size() + " retained="
                + forward.size() + " selected=" + choices.size() + " laterReadyBanks=" + ready.size()
                + " orderIndependent=true loadedFirst=true");
        context.complete();
    }

    private static void header(RegistryByteBuf buffer, UUID session, int checked, int total) {
        buffer.writeUuid(session);
        buffer.writeLong(1);
        buffer.writeVarInt(50);
        buffer.writeByte(BeaverSitesPayload.COMPLETE);
        buffer.writeVarInt(checked);
        buffer.writeVarInt(total);
        buffer.writeString("", 800);
    }

    private static void siteHeader(RegistryByteBuf buffer, BlockPos pos) {
        buffer.writeBlockPos(pos);
        buffer.writeBlockPos(pos.north(10));
        buffer.writeBlockPos(pos.north(20));
        buffer.writeByte(BeaverSitesPayload.SUITABLE);
        buffer.writeVarInt(20);
        buffer.writeVarInt(8);
        buffer.writeString("", 400);
    }

    private static void rejects(
            TestContext context, ServerWorld world, Consumer<RegistryByteBuf> malformed, String description) {
        var buffer = new RegistryByteBuf(Unpooled.buffer(), world.getRegistryManager());
        try {
            malformed.accept(buffer);
            boolean rejected = false;
            try {
                BeaverSitesPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            context.assertTrue(rejected, description + " must be rejected before reading attacker-controlled entries");
        } finally {
            buffer.release();
        }
    }

    static BeaverSiteSurvey finish(TestContext context, BeaverSiteSurvey survey) {
        context.assertTrue(
                survey.step(0) == 0 && survey.step(-1) == 0, "No work is performed without a positive step budget");
        int steps = 0;
        for (; steps < 20000 && !survey.done(); steps++) {
            BeaverRiverCondition.tick(context.getWorld(), 37);
            int used = survey.step(37);
            context.assertTrue(used >= 0 && used <= 37, "Every preview step respects its caller's finite work budget");
        }
        context.assertTrue(
                survey.done(),
                "The finite site assessment must finish rather than repeat indefinitely: " + survey.diagnostics());
        if (steps > 10000)
            System.out.println("RR_BEAVER_SITE_LONG_BOUNDED_CHECK steps=" + steps + " notice="
                    + survey.snapshot(UUID.randomUUID(), 0, 100).notice());
        return survey;
    }

    record Fixture(ServerWorld world, BlockPos origin, BlockPos cache, RiverSection section) {
        Box bounds() {
            return new Box(Vec3d.of(origin.add(-8, 0, -8)), Vec3d.of(origin.add(105, 12, 105)));
        }
    }

    static Fixture prepare(TestContext context, int coordinate, boolean trees) {
        return prepare(context, coordinate, trees, false);
    }

    static Fixture prepare(TestContext context, int coordinate, boolean trees, boolean longReach) {
        ServerWorld world = context.getWorld();
        BlockPos origin = new BlockPos(coordinate, 62, coordinate);
        for (int x = -8; x <= 104; x++)
            for (int z = -8; z <= 104; z++) {
                boolean water = fixtureWater(x, z, longReach);
                int distance = 3;
                for (int dx = -2; dx <= 2; dx++)
                    for (int dz = -2; dz <= 2; dz++)
                        if (fixtureWater(x + dx, z + dz, longReach))
                            distance = Math.min(distance, Math.max(Math.abs(dx), Math.abs(dz)));
                int ground = water ? 1 : Math.min(4, distance + 1);
                for (int y = 0; y <= 10; y++)
                    world.setBlockState(
                            origin.add(x, y, z),
                            (y <= ground ? Blocks.DIRT : water && y == 2 ? Blocks.WATER : Blocks.AIR).getDefaultState(),
                            FLAGS);
            }
        if (trees) naturalTrees(world, origin);
        BlockPos seed = origin.add(48, 2, 56), cache = origin.add(53, 5, 56);
        List<RiverSection.WaterCell> water = new ArrayList<>();
        for (int x = 42; x <= 57; x++)
            for (int z = 28; z <= 96; z++)
                if (bayWater(x, z))
                    water.add(new RiverSection.WaterCell(
                            origin.add(x, 2, z),
                            Math.abs(x - 48) + Math.abs(z - 56),
                            1,
                            true,
                            trees ? RiverSection.WOODY : 0,
                            trees,
                            0,
                            false,
                            world.getTime()));
        var section = new RiverSection(
                seed,
                water,
                List.of(new RiverSection.BankCell(
                        cache, trees ? RiverSection.WOODY : 0, trees, false, true, world.getTime())),
                false,
                false,
                world.getTime());
        BeaverRiverConditionGameTests.restoreReach(context, seed);
        // Keep this deliberately offered item-placement cell empty; flowers are
        // not a valid replacement target for an ordinary forage BlockItem.
        world.setBlockState(cache, Blocks.AIR.getDefaultState(), FLAGS);
        BeaverRiverCondition.invalidate(world, cache);
        context.assertTrue(
                BeaverRiverConditionGameTests.awaitCondition(context, seed).good(),
                "Leaving the forage footprint empty retains Good habitat");
        return new Fixture(world, origin, cache, section);
    }

    private static void naturalTrees(ServerWorld world, BlockPos origin) {
        for (BlockPos offset : List.of(
                new BlockPos(55, 5, 58), new BlockPos(42, 5, 56), new BlockPos(55, 5, 53), new BlockPos(42, 5, 51))) {
            BlockPos tree = origin.add(offset);
            for (int y = 0; y < 4; y++) world.setBlockState(tree.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    world.setBlockState(
                            tree.add(dx, 4, dz),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        }
    }

    private static boolean fixtureWater(int x, int z, boolean longReach) {
        return longReach
                ? x >= 46 && x <= 50 && z >= 0 && z <= 96 || x >= 42 && x <= 57 && z >= 30 && z <= 40
                : bayWater(x, z);
    }

    private static boolean bayWater(int x, int z) {
        return x >= 46 && x <= 50 && z >= 28 || x >= 42 && x <= 57 && z >= 30 && z <= 40;
    }

    private static int[] terrain(ServerWorld world, BlockPos origin) {
        int[] snapshot = new int[113 * 113 * 11];
        int n = 0;
        for (int x = -8; x <= 104; x++)
            for (int z = -8; z <= 104; z++)
                for (int y = 0; y <= 10; y++)
                    snapshot[n++] = Block.getRawIdFromState(world.getBlockState(origin.add(x, y, z)));
        return snapshot;
    }
}
