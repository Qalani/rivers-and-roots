package dev.riversandroots.fishery;

import dev.riversandroots.network.LandingNamePayload;
import dev.riversandroots.network.RenameLandingPayload;
import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.ComponentMap;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Real item placement, assignment diagnostics and authenticated persistent landing names. */
public final class DeliveryLandingManagementGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static RiverDeliveryLandingBlockEntity landing(TestContext test, BlockPos relative) {
        BlockPos pos = test.getAbsolutePos(relative);
        for (int y = 1; y <= 4; y++) test.getWorld().setBlockState(pos.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        test.getWorld()
                .setBlockState(
                        pos,
                        RiverDeliveryContent.LANDING
                                .getDefaultState()
                                .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                                .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                        FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) test.getWorld().getBlockEntity(pos);
        TransportHubManager.touch(test.getWorld(), landing);
        return landing;
    }

    private static TransportHubBlockEntity hub(TestContext test, BlockPos relative) {
        BlockPos pos = test.getAbsolutePos(relative);
        test.getWorld().setBlockState(pos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        return (TransportHubBlockEntity) test.getWorld().getBlockEntity(pos);
    }

    private static ServerPlayerEntity player(TestContext test, BlockPos pos) {
        var player = test.createMockCreativeServerPlayerInWorld();
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
        return player;
    }

    private static void close(ServerPlayerEntity player) {
        player.networkHandler.disconnect(Text.literal("Landing management fixture complete"));
    }

    private static void reason(
            TestContext test,
            RiverDeliveryLandingBlockEntity landing,
            FisherySkiffEntity boat,
            RiverDeliveryLandingBlockEntity.AssignmentStatus expected) {
        var check = landing.checkAssignment(boat);
        test.assertTrue(
                check.status() == expected && !check.message().isBlank(),
                "Expected useful assignment feedback " + expected + ", got " + check.status() + ": " + check.message());
        test.assertTrue(
                check.eligible() == (expected == RiverDeliveryLandingBlockEntity.AssignmentStatus.READY),
                "Only a fully validated physical assignment is enabled");
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "landing_real_item_assignment",
            skyAccess = true,
            tickLimit = 240)
    public void realItemPlacedCrewedTransportThreeBlocksFromBerthAssignsAndApproachesWithoutTeleporting(
            TestContext test) {
        SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        var source = landing(test, new BlockPos(12, 5, 17));
        var hub = hub(test, new BlockPos(20, 6, 14));
        BlockPos launch = source.launchWater().south(3);
        var crafter = test.createMockPlayer(GameMode.SURVIVAL);
        crafter.refreshPositionAndAngles(launch.getX() + .5, launch.getY() + 2.4, launch.getZ() + .5, 0, 90);
        crafter.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.TRANSPORT_SKIFF_ITEM));
        var result = FisheryContent.TRANSPORT_SKIFF_ITEM.use(world, crafter, Hand.MAIN_HAND);
        var placed =
                world.getEntitiesByClass(FisherySkiffEntity.class, new Box(launch).expand(1), boat -> boat.isAlive());
        test.assertTrue(
                result.getResult().isAccepted() && crafter.getMainHandStack().isEmpty() && placed.size() == 1,
                "The actual transport item raycast consumes one craft and places one physical hull");
        var boat = placed.getFirst();
        test.assertTrue(
                boat.isTransportSkiff() && !boat.hasCrew(),
                "The real transport recipe item produces the correct empty hull");
        var crew = new ItemStack(FisheryContent.CREW_ITEM);
        crew.set(DataComponentTypes.CUSTOM_NAME, Text.literal("River Pip"));
        crafter.setStackInHand(Hand.MAIN_HAND, crew);
        boat.interactMob(crafter, Hand.MAIN_HAND);
        test.assertTrue(
                boat.hasCrew() && crew.isEmpty(),
                "A real right-click installs and consumes the separately crafted crew");
        var module = new ItemStack(TransportSkiffModules.SPEED.getFirst());
        module.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Pip's paddle gears"));
        test.assertTrue(
                boat.setTransportModule(0, module), "A pre-fitted speed module is a real separate inventory item");
        UUID identity = boat.getUuid();
        String nickname = boat.getCrewNickname();
        Vec3d original = boat.getPos();
        test.assertTrue(
                Math.abs(original.distanceTo(source.mooringPosition()) - 3) < .00001 && source.isAssignmentNearby(boat),
                "The real item float height is correct and its three-block placement reproduces the old advertised-but-rejected radius");
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.READY);
        var planner = player(test, hub.getPos());
        try {
            ServerNetworkingImpl.getAddon(planner.networkHandler)
                    .handle(new RegistrationPayload(
                            RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
            UUID session = TransportHubManager.open(planner, hub.getPos());
            test.assertTrue(session != null, "The player opens a real negotiated transport planning session");
            var view = TransportHubManager.snapshot(session, 1, hub, false, false, "");
            test.assertTrue(
                    view.boats().stream()
                            .anyMatch(b -> b.id().equals(identity)
                                    && b.assignments().stream()
                                            .anyMatch(a -> a.source().equals(source.getPos())
                                                    && a.sourceGeneration().equals(source.generationId())
                                                    && a.eligible())),
                    "The hub's per-source assignment option agrees with the real item-placed hull's server eligibility");
            var command = new TransportActionPayload(
                    session,
                    hub.getPos(),
                    TransportActionPayload.ASSIGN,
                    source.getPos(),
                    source.generationId(),
                    BlockPos.ORIGIN,
                    TransportActionPayload.NONE,
                    identity,
                    -1);
            test.assertTrue(
                    TransportHubManager.handleAction(planner, command),
                    "The same hull now passes the actual Assign skiff command");
            test.assertTrue(
                    boat.getPos().equals(original)
                            && boat.getUuid().equals(identity)
                            && boat.ownerPos().equals(source.getPos()),
                    "Assignment binds the existing UUID without instantly moving or replacing the hull");
            TransportHubManager.handleAction(
                    planner,
                    new TransportActionPayload(
                            session,
                            hub.getPos(),
                            TransportActionPayload.CLOSE,
                            source.getPos(),
                            source.generationId(),
                            BlockPos.ORIGIN,
                            TransportActionPayload.NONE,
                            identity,
                            -1));
        } finally {
            close(planner);
        }
        Vec3d[] previous = {boat.getPos()};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    boat.getPos().distanceTo(previous[0])
                            < FisherySkiffEntity.DELIVERY_CRUISE_STEP * boat.transportSpeedMultiplier() + .01,
                    "Approaching the berth uses ordinary speed-limited local movement");
            previous[0] = boat.getPos();
            test.assertTrue(
                    boat.getUuid().equals(identity)
                            && boat.getCrewNickname().equals(nickname)
                            && boat.isEmpty()
                            && ItemStack.areItemsAndComponentsEqual(
                                    boat.moduleInventory().getStack(0), module),
                    "Assignment and approach preserve the same crew, hull, empty cargo and exact fitted module");
        });
        test.runAtTick(200, () -> {
            test.assertTrue(
                    boat.docked() && boat.getPos().squaredDistanceTo(source.mooringPosition()) < .12 * .12,
                    "The item-placed hull reaches its real assigned berth through the water: " + boat.getPos() + " / "
                            + source.status());
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "landing_assignment_diagnostics",
            skyAccess = true)
    public void eachAssignmentBlockerHasPreciseFeedbackAndCannotBypassCargoOrPhysicalWaterGuards(TestContext test) {
        SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        var source = landing(test, new BlockPos(12, 5, 17));
        BlockPos launch = source.launchWater().south(3);
        var fishing = FisheryTestProvisioning.placeCrewed(test, launch, Direction.SOUTH);
        reason(test, source, fishing, RiverDeliveryLandingBlockEntity.AssignmentStatus.WRONG_HULL);
        fishing.discard();
        var boat = FisheryTestProvisioning.placeTransportCrewed(test, launch, Direction.SOUTH);
        boat.prepareUncrewed();
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.NO_CREW);
        test.assertTrue(
                boat.installCrew(new ItemStack(FisheryContent.CREW_ITEM)),
                "The required crew can be installed separately");
        ItemStack parcel = new ItemStack(Items.OAK_LOG, 7);
        parcel.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Keep this parcel"));
        boat.setStack(0, parcel.copy());
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.HAS_CARGO);
        test.assertTrue(
                !source.assignSkiff(boat)
                        && boat.getStack(0).getCount() == 7
                        && ItemStack.areItemsAndComponentsEqual(boat.getStack(0), parcel),
                "A refused assignment leaves all actual named cargo aboard");
        boat.removeStack(0);
        boat.bindDelivery(source.getPos().east(20), source.getPos().east(20), UUID.randomUUID());
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.ALREADY_ASSIGNED_ELSEWHERE);
        boat.releaseFromFishery();
        Vec3d original = boat.getPos();
        boat.setPosition(original.add(0, 1, 0));
        test.assertTrue(
                source.isAssignmentNearby(boat),
                "A wrong-height hull remains visible so the hub can explain its problem");
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.WRONG_WATER_LEVEL);
        boat.setPosition(original.add(12, 0, 0));
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.TOO_FAR);
        boat.setPosition(original);
        world.setBlockState(source.launchWater(), Blocks.STONE.getDefaultState(), FLAGS);
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.NO_OPEN_WATER);
        world.setBlockState(source.launchWater(), Blocks.WATER.getDefaultState(), FLAGS);
        BlockPos bank = source.launchWater().south(2);
        world.setBlockState(bank, Blocks.STONE.getDefaultState(), FLAGS);
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.APPROACH_BLOCKED);
        test.assertTrue(
                !source.assignSkiff(boat) && boat.getPos().equals(original) && boat.ownerPos() == null,
                "Being within range never teleports an unassigned craft through a bank");
        world.setBlockState(bank, Blocks.WATER.getDefaultState(), FLAGS);
        var obstruction = FisheryTestProvisioning.placeTransportCrewed(
                test, source.launchWater().south(), Direction.SOUTH);
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.APPROACH_BLOCKED);
        obstruction.discard();
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.READY);
        test.assertTrue(
                source.assignSkiff(boat), "Clearing the actual approach makes the existing craft eligible immediately");
        reason(test, source, boat, RiverDeliveryLandingBlockEntity.AssignmentStatus.ALREADY_ASSIGNED_HERE);
        var extra = FisheryTestProvisioning.placeTransportCrewed(test, launch.east(2), Direction.SOUTH);
        reason(test, source, extra, RiverDeliveryLandingBlockEntity.AssignmentStatus.NO_FREE_BERTH);
        test.assertTrue(
                !source.assignSkiff(extra) && source.assignedSkiffs().size() == 1 && extra.ownerPos() == null,
                "A second craft cannot take an occupied berth");
        boat.discard();
        extra.discard();
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_name_persistence")
    public void landingNamesSaveThroughTheActualMenuPersistInNbtAndAppearInHubLabelsWithoutChangingCargo(
            TestContext test) {
        var source = landing(test, new BlockPos(3, 2, 3));
        var target = landing(test, new BlockPos(7, 2, 3));
        var hub = hub(test, new BlockPos(3, 3, 7));
        test.assertTrue(source.configureDestination(target), "The named source retains a pre-existing destination");
        source.setStack(0, new ItemStack(Items.OAK_LOG, 23));
        source.setFilter(new ItemStack(Items.OAK_LOG));
        NbtCompound customData = new NbtCompound();
        customData.putString("HarbourNote", "Keep custom components");
        var component = NbtComponent.of(customData);
        source.setComponents(ComponentMap.builder()
                .add(DataComponentTypes.CUSTOM_DATA, component)
                .build());
        UUID generation = source.generationId();
        var player = player(test, source.getPos());
        try {
            var menu = new RiverDeliveryScreenHandler(41, player.getInventory(), source);
            player.currentScreenHandler = menu;
            test.assertTrue(
                    RiverDeliveryScreenHandler.handleRename(
                            player, new RenameLandingPayload(41, "  Otter's Reach – Élan  ")),
                    "A current nearby menu accepts a plain Unicode landing name");
            test.assertTrue(
                    source.getDisplayName().getString().equals("Otter's Reach – Élan")
                            && source.getCustomName() != null,
                    "The saved label uses the standard trimmed container custom name");
            test.assertTrue(
                    component.equals(source.getComponents().get(DataComponentTypes.CUSTOM_DATA)),
                    "Renaming also preserves unrelated custom block components");
            var restored = new RiverDeliveryLandingBlockEntity(source.getPos(), source.getCachedState());
            restored.setWorld(test.getWorld());
            restored.read(
                    source.createNbt(test.getWorld().getRegistryManager()),
                    test.getWorld().getRegistryManager());
            test.assertTrue(
                    restored.getDisplayName().getString().equals("Otter's Reach – Élan")
                            && restored.generationId().equals(generation)
                            && restored.destinationMatches(target)
                            && restored.getStack(0).getCount() == 23
                            && restored.filterStack().isOf(Items.OAK_LOG),
                    "Save/load preserves the name together with the same station identity, destination, filter and cargo");
            var snapshot = TransportHubManager.snapshot(UUID.randomUUID(), 1, hub, false, false, "");
            test.assertTrue(
                    snapshot.landings().stream()
                            .anyMatch(l ->
                                    l.pos().equals(source.getPos()) && l.name().equals("Otter's Reach – Élan")),
                    "Hub labels read the actual persisted custom landing name");
            test.assertTrue(
                    RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(41, "   "))
                            && source.getCustomName() != null
                            && source.getDisplayName().getString().equals(source.generatedName(test.getWorld()))
                            && !source.getDisplayName().getString().equals("Delivery Landing"),
                    "Clearing the field restores a generated name rather than the shared default");
            test.assertTrue(
                    source.generationId().equals(generation)
                            && source.destinationMatches(target)
                            && source.getStack(0).getCount() == 23,
                    "Renaming and resetting never replace route identity or mutate real cargo");
        } finally {
            close(player);
        }
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_name_generation", tickLimit = 40)
    public void unnamedLandingsTakeDistinctGeneratedNamesAndKeepPlayerNames(TestContext test) {
        var named = landing(test, new BlockPos(1, 2, 1));
        named.setLandingName("Otter's Reach");
        List<RiverDeliveryLandingBlockEntity> fresh = List.of(
                landing(test, new BlockPos(3, 2, 1)),
                landing(test, new BlockPos(5, 2, 1)),
                landing(test, new BlockPos(7, 2, 1)));
        test.assertTrue(fresh.getFirst().getCustomName() == null, "A freshly placed landing starts unnamed");
        test.runAtTick(5, () -> {
            java.util.Set<String> names = new java.util.HashSet<>();
            names.add(named.getDisplayName().getString());
            for (var landing : fresh) names.add(landing.getDisplayName().getString());
            test.assertTrue(
                    names.size() == 4 && !names.contains("Delivery Landing"),
                    "Each nearby landing reads differently in the hub: " + names);
            test.assertTrue(
                    named.getDisplayName().getString().equals("Otter's Reach"),
                    "A name the player chose is never replaced");
            var restored = new RiverDeliveryLandingBlockEntity(
                    fresh.getFirst().getPos(), fresh.getFirst().getCachedState());
            restored.setWorld(test.getWorld());
            restored.read(
                    fresh.getFirst().createNbt(test.getWorld().getRegistryManager()),
                    test.getWorld().getRegistryManager());
            test.assertTrue(
                    restored.getDisplayName().equals(fresh.getFirst().getDisplayName()),
                    "A generated name is saved like any other and does not change on reload");
            test.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_destination_name", tickLimit = 60)
    public void aLandingMenuNamesItsDestinationAndFollowsARename(TestContext test) {
        var source = landing(test, new BlockPos(3, 2, 3));
        var target = landing(test, new BlockPos(7, 2, 3));
        target.setLandingName("Willow Wharf");
        test.assertTrue(source.destinationName().isEmpty(), "An unlinked landing has no destination name");
        test.assertTrue(source.configureDestination(target), "The fixture links two landings");
        test.assertTrue(
                source.destinationName().equals("Willow Wharf"), "Linking records the destination's current name");
        target.setLandingName("Heron Steps");
        test.runAtTick(30, () -> {
            test.assertTrue(
                    source.destinationName().equals("Heron Steps"),
                    "A rename at the loaded destination reaches the sending landing's menu");
            var restored = new RiverDeliveryLandingBlockEntity(source.getPos(), source.getCachedState());
            restored.setWorld(test.getWorld());
            restored.read(
                    source.createNbt(test.getWorld().getRegistryManager()),
                    test.getWorld().getRegistryManager());
            test.assertTrue(
                    restored.destinationName().equals("Heron Steps"),
                    "The name is saved, for when the destination is not loaded");
            test.assertTrue(
                    source.requestClear()
                            && source.destination() == null
                            && source.destinationName().isEmpty(),
                    "Clearing the route forgets the destination name");
            test.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_name_authority")
    public void invalidRemoteClosedAndReplacedMenuRenameRequestsCannotEditALanding(TestContext test) {
        var source = landing(test, new BlockPos(3, 2, 3));
        source.setLandingName("Original name");
        source.setStack(0, new ItemStack(Items.DIAMOND, 4));
        var player = player(test, source.getPos());
        try {
            var menu = new RiverDeliveryScreenHandler(42, player.getInventory(), source);
            player.currentScreenHandler = menu;
            test.assertFalse(
                    RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(43, "Wrong menu")),
                    "A different screen sync ID cannot rename the open landing");
            for (String name : List.of("x".repeat(49), "Hidden\nline", "\u00a7cColour", "Hidden\u202Eorder"))
                test.assertFalse(
                        RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(42, name)),
                        "Oversized, control or formatting text is rejected");
            player.setPosition(source.getPos().toCenterPos().add(40, 0, 0));
            test.assertFalse(
                    RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(42, "Remote edit")),
                    "A stale open menu cannot rename from outside interaction range");
            player.setPosition(source.getPos().toCenterPos().add(0, 1, 0));
            player.currentScreenHandler = player.playerScreenHandler;
            test.assertFalse(
                    RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(42, "Closed edit")),
                    "A closed menu is not an editing capability");
            player.currentScreenHandler = menu;
            NbtCompound changed = source.createNbt(test.getWorld().getRegistryManager());
            changed.putUuid("DeliveryGeneration", UUID.randomUUID());
            source.read(changed, test.getWorld().getRegistryManager());
            test.assertFalse(
                    RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(42, "Stale generation")),
                    "An opening generation cannot address a later landing identity");
            test.assertTrue(
                    source.getDisplayName().getString().equals("Original name")
                            && source.getStack(0).getCount() == 4,
                    "All rejected edits preserve the name and inventory");
            var fresh = new RiverDeliveryScreenHandler(44, player.getInventory(), source);
            player.currentScreenHandler = fresh;
            var state = source.getCachedState();
            test.getWorld().setBlockState(source.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
            test.getWorld().setBlockState(source.getPos(), state, FLAGS);
            var replacement = RiverDeliveryLandingBlockEntity.loaded(test.getWorld(), source.getPos());
            test.assertTrue(
                    replacement != null && !replacement.generationId().equals(source.generationId()),
                    "A rebuilt block is a distinct landing");
            test.assertFalse(
                    RiverDeliveryScreenHandler.handleRename(player, new RenameLandingPayload(44, "Replacement edit")),
                    "The old menu cannot mutate a replacement at the same coordinates");
            test.assertTrue(
                    replacement.getCustomName() == null,
                    "A rejected stale packet leaves the replacement's default name intact");
        } finally {
            close(player);
        }
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_name_packets")
    public void boundedRenameAndConfirmationPacketsRoundTripAndOversizedInputIsRejected(TestContext test) {
        var buffer = new RegistryByteBuf(Unpooled.buffer(), test.getWorld().getRegistryManager());
        try {
            var rename = new RenameLandingPayload(17, "Reedbank North");
            RenameLandingPayload.CODEC.encode(buffer, rename);
            test.assertTrue(
                    rename.equals(RenameLandingPayload.CODEC.decode(buffer)),
                    "The menu identity and plain name cross the actual C2S codec unchanged");
            buffer.clear();
            var confirmation = new LandingNamePayload(17, "Reedbank North", true, "Landing name saved.");
            LandingNamePayload.CODEC.encode(buffer, confirmation);
            test.assertTrue(
                    confirmation.equals(LandingNamePayload.CODEC.decode(buffer)),
                    "The authoritative S2C name acknowledgement round-trips");
            buffer.clear();
            buffer.writeVarInt(17);
            buffer.writeString("x".repeat(49));
            boolean refused = false;
            try {
                RenameLandingPayload.CODEC.decode(buffer);
            } catch (RuntimeException expected) {
                refused = true;
            }
            test.assertTrue(refused, "Oversized names are bounded before a rename handler executes");
        } finally {
            buffer.release();
        }
        test.complete();
    }
}
