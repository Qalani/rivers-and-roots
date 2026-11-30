package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlock;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Physical habitat, bounded work and the actual forage gate share one quality definition. */
public final class BeaverRiverConditionGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_restoration",
            skyAccess = true,
            tickLimit = 100)
    public void physicalRestorationQualifiesATreelessRiverAndLaterDamageRevokesIt(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        channel(world, origin, 22, false);
        BlockPos water = origin.add(24, 3, 22);
        NbtCompound before = BeaverEngineering.state(world).writeNbt(new NbtCompound(), world.getRegistryManager());
        var forcedBefore = new HashSet<>(world.getForcedChunks());
        var bare = awaitCondition(context, water);
        context.assertTrue(
                bare.status() == BeaverRiverCondition.Status.NEEDS_RESTORATION && bare.quality() < bare.required(),
                "An open but bare channel must need restoration: " + bare.summary());
        context.assertTrue(
                bare.summary().contains("plants") && bare.summary().contains(bare.quality() + "/100"),
                "The poor-river readout gives the measured score and practical planting advice");

        vegetation(world, origin, 22, true);
        BeaverRiverCondition.invalidate(world, origin.add(24, 4, 21));
        context.assertTrue(
                BeaverRiverCondition.request(world, water).pending(),
                "Player restoration schedules fresh evidence instead of reusing the bare score");
        var restored = awaitCondition(context, water);
        RiverSection actual = scan(context, water);
        context.assertTrue(
                restored.good() && restored.quality() >= 60,
                "A healthy meadow river can attract beavers without trees: " + restored.summary());
        context.assertTrue(
                actual.water().stream().noneMatch(c -> c.woodyCover() || (c.plantMask() & RiverSection.WOODY) != 0),
                "The successful physical fixture contains no logs, leaves or woody-cover subsidy");
        context.assertTrue(
                restored.quality() == RiverEcology.quality(actual),
                "Beaver attraction uses exactly the restoration system's current physical quality");
        context.assertTrue(
                actual.water().size() == 105 && restored.waterCells() == 105,
                "Every connected column in the local channel is measured");
        context.assertTrue(
                before.equals(BeaverEngineering.state(world).writeNbt(new NbtCompound(), world.getRegistryManager()))
                        && forcedBefore.equals(new HashSet<>(world.getForcedChunks())),
                "Read-only condition requests never register colonies, mutate construction history or force chunks");

        vegetation(world, origin, 22, false);
        BeaverRiverCondition.invalidate(world, origin.add(24, 4, 21));
        var revoked = BeaverRiverCondition.request(world, water);
        context.assertTrue(
                revoked.pending() && !revoked.good(), "Removing habitat revokes cached Good approval immediately");
        var damaged = awaitCondition(context, water);
        context.assertTrue(
                damaged.status() == BeaverRiverCondition.Status.NEEDS_RESTORATION && damaged.quality() < 60,
                "A newly degraded river cannot retain an earlier green recommendation");
        System.out.println("RR_BEAVER_CONDITION_PHYSICAL bare=" + bare.quality() + " restoredTreeless="
                + restored.quality() + " damaged=" + damaged.quality() + " cells=" + restored.waterCells());
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_disconnected",
            skyAccess = true,
            tickLimit = 100)
    public void nearbyDisconnectedWaterCannotBorrowAHealthyScoreAndRepeatedRequestsMakeProgress(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        channel(world, origin, 10, true);
        channel(world, origin, 34, false);
        BlockPos healthy = origin.add(24, 3, 10), poor = origin.add(24, 3, 34);
        var good = BeaverRiverCondition.request(world, healthy);
        var bad = BeaverRiverCondition.request(world, poor);
        context.assertTrue(
                good.pending() && bad.pending(), "Both physical observations are queued without a synchronous scan");
        context.assertTrue(
                BeaverRiverCondition.tick(world, 0) == 0 && BeaverRiverCondition.tick(world, -4) == 0,
                "Zero or negative world budgets inspect nothing");
        int iterations = 0;
        while ((good.pending() || bad.pending()) && iterations++ < 4000) {
            int used = BeaverRiverCondition.tick(world, 7);
            context.assertTrue(used >= 0 && used <= 7, "All concurrent local assessments share the same finite budget");
            good = BeaverRiverCondition.request(world, healthy);
            bad = BeaverRiverCondition.request(world, poor);
        }
        context.assertTrue(
                good.good() && bad.status() == BeaverRiverCondition.Status.NEEDS_RESTORATION,
                "A degraded pond only 24 blocks away cannot borrow the neighbouring healthy reach: " + good.summary()
                        + " / " + bad.summary());
        context.assertTrue(
                good.waterCells() == 105 && bad.waterCells() == 105,
                "Each assessment is confined to its own connected water body");
        context.assertTrue(iterations < 4000, "Frequent readout requests do not restart or starve bounded scans");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_stacked_water",
            skyAccess = true,
            tickLimit = 100)
    public void anUnrelatedUpperRiverCannotQualifyTheLowerEntranceInTheSameColumn(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        channel(world, origin, 22, false);
        // An independent elevated stream directly above the bare lower river is
        // inside the table scanner's normal vertical seed-search window.
        for (int x = 3; x <= 43; x++)
            for (int z = 19; z <= 27; z++)
                for (int y = 8; y <= 10; y++) set(world, origin.add(x, y, z), Blocks.DIRT.getDefaultState());
        channel(world, origin.up(7), 22, true);
        BlockPos lower = origin.add(24, 3, 22), upper = lower.up(7);
        var lowerCondition = awaitCondition(context, lower);
        var upperCondition = awaitCondition(context, upper);
        context.assertTrue(
                upperCondition.good(),
                "The independent upper stream is physically healthy: " + upperCondition.summary());
        context.assertTrue(
                lowerCondition.status() == BeaverRiverCondition.Status.NEEDS_RESTORATION
                        && lowerCondition.quality() < 60,
                "The bare lower entrance cannot borrow the upper stream's Good condition: " + lowerCondition.summary());
        var scanner = ConnectedRiverScanner.fromExactSurface(world, lower, BeaverRiverCondition.range());
        for (int step = 0; step < 10000 && !scanner.isDone(); step++) scanner.step(31);
        context.assertTrue(
                scanner.isDone()
                        && scanner.result().seed().equals(lower)
                        && scanner.result().water().stream()
                                .allMatch(c -> c.pos().getY() == lower.getY()),
                "Exact-entrance scanning retains the selected surface and follows only its connected water");
        context.assertTrue(
                lowerCondition.waterCells() == 105 && upperCondition.waterCells() == 105,
                "Vertical separation never merges either river's evidence");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_bucket_pickup",
            skyAccess = true,
            tickLimit = 100)
    public void actualBucketPickupRevokesApprovalAndPreservesWaterloggedStructureOwnership(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        channel(world, origin, 22, true);
        BlockPos entrance = origin.add(24, 3, 22), source = origin.add(20, 3, 23), structure = origin.add(24, 3, 21);
        var player = context.createMockCreativeServerPlayerInWorld();
        var data = BeaverEngineering.state(world);
        try {
            context.assertTrue(
                    awaitCondition(context, entrance).good(),
                    "Bucket testing begins with a real Good river assessment");
            player.refreshPositionAndAngles(source.getX() + .5, source.getY() + 2, source.getZ() + .5, 0, 90);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.BUCKET));
            var pickup = Items.BUCKET.use(world, player, Hand.MAIN_HAND);
            context.assertTrue(
                    pickup.getResult().isAccepted()
                            && world.getFluidState(source).isEmpty(),
                    "The normal bucket item actually removes the selected river source");
            context.assertTrue(
                    BeaverRiverCondition.request(world, entrance).pending(),
                    "Successful fluid pickup immediately revokes cached Good without waiting for its TTL");

            // This is a planted bank. Clear the unsupported flower before replacing
            // its soil with a slab, so the real bucket ray always reaches the slab
            // rather than a position-dependent, randomly offset flower outline.
            set(world, structure.up(), Blocks.AIR.getDefaultState());
            set(world, structure, Blocks.OAK_SLAB.getDefaultState().with(Properties.WATERLOGGED, true));
            BeaverEngineering.recordPlayerPlacement(world, player, structure);
            context.assertTrue(
                    awaitCondition(context, entrance).good(),
                    "The remaining planted reach is Good before draining a nearby owned slab");
            player.refreshPositionAndAngles(structure.getX() + .5, structure.getY() + 2, structure.getZ() + .5, 0, 90);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.BUCKET));
            var slabPickup = Items.BUCKET.use(world, player, Hand.MAIN_HAND);
            context.assertTrue(
                    slabPickup.getResult().isAccepted()
                            && world.getBlockState(structure).isOf(Blocks.OAK_SLAB)
                            && !world.getBlockState(structure).get(Properties.WATERLOGGED),
                    "The actual empty-bucket interaction removes water while leaving the slab in place");
            context.assertTrue(
                    data.playerPlaced.contains(structure.asLong())
                            && BeaverEngineering.knownPlayerBuild(world, structure),
                    "Draining a waterlogged player structure never deletes its ownership or protection");
            context.assertTrue(
                    BeaverRiverCondition.request(world, entrance).pending(),
                    "Waterlogged fluid pickup also invalidates nearby condition evidence");

            var current = awaitCondition(context, entrance);
            context.assertTrue(current.good(), "The residual healthy river remains eligible after reassessment");
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.BUCKET));
            var failed = Items.BUCKET.use(world, player, Hand.MAIN_HAND);
            context.assertTrue(
                    !failed.getResult().isAccepted()
                            && BeaverRiverCondition.request(world, entrance).equals(current),
                    "An unsuccessful drain of the now-dry slab does not restart a valid condition assessment");
            context.complete();
        } finally {
            data.playerPlaced.remove(structure.asLong());
            set(world, structure, Blocks.DIRT.getDefaultState());
            player.networkHandler.disconnect(Text.literal("River condition bucket fixture complete"));
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_evidence",
            skyAccess = true,
            tickLimit = 100)
    public void normalRangeBoundaryIsAllowedButMissingOrRetainedEvidenceNeverApprovesAttraction(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        List<BlockPos> path = new ArrayList<>();
        for (int x = 5; x <= 40; x++) path.add(origin.add(x, 3, 8));
        for (int z = 9; z <= 43; z++) path.add(origin.add(40, 3, z));
        for (int n = 0; n < path.size(); n++) {
            BlockPos p = path.get(n);
            water(world, p, n % 2 == 0 ? 2 : 1);
            if (n % 2 == 0) set(world, p.down(), Blocks.SEAGRASS.getDefaultState());
            BlockPos bank = n < 36 ? p.north().up() : p.east().up();
            set(world, bank, (n % 2 == 0 ? Blocks.DANDELION : Blocks.SUGAR_CANE).getDefaultState());
        }
        RiverSection physical = scan(context, path.getFirst());
        context.assertTrue(
                physical.limited()
                        && !physical.unloadedEdges()
                        && physical.maxPathDistance() == BeaverRiverCondition.range(),
                "The actual bent river ends this assessment at its configured water-step boundary");
        context.assertTrue(
                BeaverRiverCondition.assess(physical, 60).good(),
                "An ordinary 48-step range boundary is not missing terrain");
        var missing = new RiverSection(
                physical.seed(), physical.water(), physical.banks(), true, true, physical.surveyedAt());
        var retained = new RiverSection(
                physical.seed(),
                physical.water(),
                physical.banks(),
                true,
                false,
                physical.surveyedAt(),
                false,
                1,
                0,
                0,
                List.of());
        var capacity = new RiverSection(
                physical.seed(),
                physical.water(),
                physical.banks(),
                true,
                false,
                physical.surveyedAt(),
                true,
                0,
                0,
                0,
                List.of());
        for (var incomplete : List.of(missing, retained, capacity)) {
            var result = BeaverRiverCondition.assess(incomplete, 60);
            context.assertTrue(
                    result.complete()
                            && !result.good()
                            && result.status() == BeaverRiverCondition.Status.UNEXPLORED
                            && result.quality() == -1,
                    "Missing, retained or capacity-truncated evidence must finish with an explanation, never a false Good score");
        }
        BlockPos unloaded = new BlockPos(26_000_000, 64, 26_000_000);
        context.assertTrue(
                world.getChunkManager().getWorldChunk(unloaded.getX() >> 4, unloaded.getZ() >> 4) == null,
                "The remote read-only probe starts unloaded");
        var forced = new HashSet<>(world.getForcedChunks());
        var result = BeaverRiverCondition.request(world, unloaded);
        context.assertTrue(
                result.status() == BeaverRiverCondition.Status.UNEXPLORED
                        && !result.pending()
                        && world.getChunkManager().getWorldChunk(unloaded.getX() >> 4, unloaded.getZ() >> 4) == null
                        && forced.equals(new HashSet<>(world.getForcedChunks())),
                "Asking about an unloaded entrance completes usefully without loading it or allocating a force ticket");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_expiry",
            skyAccess = true,
            tickLimit = 460)
    public void cachedGoodExpiresAfterExternalTerrainChangesEvenWithoutAPlayerEditEvent(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        channel(world, origin, 22, true);
        BlockPos entrance = origin.add(24, 3, 22);
        var initial = awaitCondition(context, entrance);
        context.assertTrue(initial.good(), "The expiry fixture begins with a measured healthy reach");
        // Deliberately omit the normal player invalidation hook to model an external
        // terrain change. Expiry still guarantees it cannot keep Good indefinitely.
        vegetation(world, origin, 22, false);
        long completed = world.getTime();
        context.waitAndRun(BeaverRiverCondition.FRESH_TICKS + 2, () -> {
            context.assertTrue(
                    world.getTime() - completed >= BeaverRiverCondition.FRESH_TICKS,
                    "The observation has reached its finite lifetime");
            var stale = BeaverRiverCondition.request(world, entrance);
            context.assertTrue(stale.pending() && !stale.good(), "Expired approval is withdrawn before rescanning");
            context.assertTrue(
                    awaitCondition(context, entrance).status() == BeaverRiverCondition.Status.NEEDS_RESTORATION,
                    "The new observation sees external habitat loss instead of perpetually preserving cached Good");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_condition_forage_gate",
            skyAccess = true,
            tickLimit = 100)
    public void poorRiverCannotConsumeForageSpawnOrResumeWorkersButRestorationUnlocksTheSameColony(
            TestContext context) {
        var world = context.getWorld();
        BlockPos origin = prepare(context);
        channel(world, origin, 22, false);
        BlockPos cachePos = origin.add(24, 4, 20);
        set(world, cachePos, BeaverContent.FORAGE_CACHE.getDefaultState());
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(cachePos);
        context.assertTrue(cache != null, "The real forage block entity exists");
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        cache.setOwner(player.getUuid());
        BlockPos entrance = BeaverForageBlockEntity.findWater(world, cachePos, BeaverForageBlockEntity.WATER_RADIUS);
        context.assertTrue(entrance != null, "The bare river has a physically accessible entrance");
        var data = BeaverEngineering.state(world);
        UUID id = UUID.randomUUID();
        var colony = new BeaverEngineeringState.Colony(id, entrance, player.getUuid(), world.getTime());
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        colony.notice = "Old natural-bank restriction";
        data.colonies.put(id, colony);
        BeaverEntity worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The existing-worker fixture exists");
        worker.refreshPositionAndAngles(entrance.getX() + 1.5, entrance.getY() + .2, entrance.getZ() + .5, 0, 0);
        worker.setColony(id);
        worker.setAiDisabled(true);
        worker.setPersistent();
        context.assertTrue(world.spawnEntity(worker), "The stranded colony has one surviving worker");
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING),
                griefing = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(true, world.getServer());
            int animals = world.getEntitiesByClass(BeaverEntity.class, new Box(entrance).expand(40), b -> true)
                    .size();
            NbtCompound before = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            context.assertFalse(
                    cache.tryRecruit(world),
                    "A pending condition check cannot consume forage or resume a failed colony");
            var poor = awaitCondition(context, entrance);
            context.assertTrue(!poor.good(), "The accessible bare channel is below the main attraction requirement");
            for (int n = 0; n < 5; n++)
                context.assertFalse(
                        cache.tryRecruit(world), "Repeated arrivals remain blocked by poor river condition");
            player.setSneaking(true);
            String retry = cache.interact(player);
            player.setSneaking(false);
            context.assertTrue(
                    retry.contains("/100") && cache.status().contains("/100"),
                    "Automatic and explicit retry paths both expose the same river-quality readout");
            context.assertTrue(
                    before.equals(data.writeNbt(new NbtCompound(), world.getRegistryManager()))
                            && colony.phase == BeaverEngineeringState.Phase.ABANDONED
                            && colony.planningRetries == 0,
                    "Poor habitat never silently restarts or reuses an old colony");
            context.assertTrue(
                    !world.getBlockState(cachePos).get(BeaverForageBlock.SPENT)
                            && !cache.createNbt(world.getRegistryManager()).containsUuid("Colony")
                            && world.getEntitiesByClass(BeaverEntity.class, new Box(entrance).expand(40), b -> true)
                                            .size()
                                    == animals,
                    "Poor habitat leaves the placed forage unspent and produces no additional animals");

            vegetation(world, origin, 22, true);
            BeaverRiverCondition.invalidate(world, origin.add(24, 4, 21));
            context.assertTrue(
                    awaitCondition(context, entrance).good(),
                    "Physical planting and aquatic diversity restore this same treeless reach");
            context.assertTrue(
                    cache.tryRecruit(world),
                    "A restored Good river unlocks the actual cache and surviving colony: " + cache.status());
            context.assertTrue(
                    colony.phase == BeaverEngineeringState.Phase.PLANNING
                            && colony.planningRetries == 1
                            && cache.createNbt(world.getRegistryManager())
                                    .getUuid("Colony")
                                    .equals(id),
                    "Restoration reuses the same colony identity and queues its engineering plan");
            context.assertTrue(
                    world.getBlockState(cachePos).get(BeaverForageBlock.SPENT)
                            && id.equals(worker.colonyId())
                            && world.getEntitiesByClass(BeaverEntity.class, new Box(entrance).expand(40), b -> true)
                                            .size()
                                    == animals,
                    "A successful restoration consumes the one cache and preserves existing workers without spawning duplicates");
            context.complete();
        } finally {
            player.setSneaking(false);
            worker.discard();
            data.colonies.remove(id);
            set(world, cachePos, Blocks.AIR.getDefaultState());
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(griefing, world.getServer());
        }
    }

    /** Existing attraction/survey fixtures must pump the real bounded gate, not disable it. */
    public static BeaverRiverCondition.Assessment awaitCondition(TestContext context, BlockPos water) {
        var world = context.getWorld();
        var result = BeaverRiverCondition.request(world, water);
        int steps = 0;
        while (result.pending() && steps++ < 10000) {
            int used = BeaverRiverCondition.tick(world, 37);
            context.assertTrue(used >= 0 && used <= 37, "River condition obeys its finite shared world-work budget");
            result = BeaverRiverCondition.request(world, water);
        }
        context.assertTrue(
                result.complete(),
                "Repeated bounded condition updates must reach a terminal assessment: " + result.summary());
        return result;
    }
    /** Physically improve an existing bare test reach without disabling the quality gate. */
    public static BeaverRiverCondition.Assessment restoreReach(TestContext context, BlockPos seed) {
        ServerWorld world = context.getWorld();
        RiverSection section = scan(context, seed);
        context.assertTrue(
                !section.water().isEmpty() && !section.unloadedEdges(),
                "A healthy fixture starts from fully observed connected water");
        for (var cell : section.water()) {
            BlockPos p = cell.pos();
            if (Math.floorMod(p.getX() + p.getZ(), 3) != 0) continue;
            if (cell.depth() == 1) {
                BlockState bed = world.getBlockState(p.down());
                if (!(bed.isIn(BlockTags.DIRT)
                        || bed.isOf(Blocks.SAND)
                        || bed.isOf(Blocks.CLAY)
                        || bed.isOf(Blocks.GRAVEL))) continue;
                if (!world.getBlockState(p.down(2)).isSolidBlock(world, p.down(2))) set(world, p.down(2), bed);
                set(world, p.down(), Blocks.SEAGRASS.getDefaultState());
            } else {
                BlockPos floor = p.down(cell.depth() - 1);
                if (world.getFluidState(floor).isIn(FluidTags.WATER))
                    set(world, floor, Blocks.SEAGRASS.getDefaultState());
            }
        }
        for (var bank : section.banks()) {
            BlockPos p = bank.pos();
            BlockState state = world.getBlockState(p);
            if (bank.plantable()
                    && (state.isAir() || state.isReplaceable())
                    && state.getFluidState().isEmpty()) {
                BlockState plant =
                        ((p.getX() + p.getZ()) % 2 == 0 ? Blocks.DANDELION : Blocks.SUGAR_CANE).getDefaultState();
                if (!plant.canPlaceAt(world, p)) plant = Blocks.DANDELION.getDefaultState();
                if (plant.canPlaceAt(world, p)) set(world, p, plant);
            }
        }
        BeaverRiverCondition.invalidate(world, seed);
        var result = awaitCondition(context, seed);
        context.assertTrue(
                result.good(),
                "The physically restored fixture must pass the actual configured attraction requirement: "
                        + result.summary());
        return result;
    }

    private static RiverSection scan(TestContext context, BlockPos seed) {
        var scanner = new ConnectedRiverScanner(context.getWorld(), seed, seed, BeaverRiverCondition.range());
        int steps = 0;
        while (!scanner.isDone() && steps++ < 10000) scanner.step(31);
        context.assertTrue(scanner.isDone(), "The independent physical observation finishes");
        return scanner.result();
    }

    private static BlockPos prepare(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        int roof = (int) Math.ceil(context.getTestBox().maxY) - origin.getY();
        for (int x = 0; x < 48; x++)
            for (int z = 0; z < 48; z++) {
                for (int y = 0; y <= 3; y++) set(world, origin.add(x, y, z), Blocks.DIRT.getDefaultState());
                for (int y = 4; y <= Math.max(12, roof); y++)
                    set(world, origin.add(x, y, z), Blocks.AIR.getDefaultState());
            }
        BeaverRiverCondition.invalidate(world, origin.add(24, 3, 24));
        return origin;
    }

    private static void channel(ServerWorld world, BlockPos origin, int z, boolean restored) {
        for (int x = 6; x <= 40; x++)
            for (int across = 0; across < 3; across++) water(world, origin.add(x, 3, z + across), x % 2 == 0 ? 2 : 1);
        vegetation(world, origin, z, restored);
    }

    private static void vegetation(ServerWorld world, BlockPos origin, int z, boolean restored) {
        for (int x = 6; x <= 40; x++) {
            set(
                    world,
                    origin.add(x, 4, z - 1),
                    restored
                            ? (x % 2 == 0 ? Blocks.DANDELION : Blocks.SUGAR_CANE).getDefaultState()
                            : Blocks.AIR.getDefaultState());
            set(
                    world,
                    origin.add(x, 4, z + 3),
                    restored
                            ? (x % 2 == 0 ? Blocks.SUGAR_CANE : Blocks.DANDELION).getDefaultState()
                            : Blocks.AIR.getDefaultState());
            if (x % 2 == 0)
                set(world, origin.add(x, 2, z + 1), (restored ? Blocks.SEAGRASS : Blocks.WATER).getDefaultState());
        }
    }

    private static void water(ServerWorld world, BlockPos pos, int depth) {
        set(world, pos.down(depth), Blocks.DIRT.getDefaultState());
        for (int d = 0; d < depth; d++) set(world, pos.down(d), Blocks.WATER.getDefaultState());
    }

    private static void set(ServerWorld world, BlockPos pos, BlockState state) {
        world.setBlockState(pos, state, FLAGS);
    }
}
