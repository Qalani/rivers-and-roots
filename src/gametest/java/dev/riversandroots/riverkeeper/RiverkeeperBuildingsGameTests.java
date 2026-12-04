package dev.riversandroots.riverkeeper;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;

/** Real placement, walkable shapes, persistence, ownership and one-item demolition. */
public final class RiverkeeperBuildingsGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private static void site(TestContext context, BlockPos center) {
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++)
                for (int y = -1; y <= 5; y++)
                    context.getWorld()
                            .setBlockState(
                                    center.add(x, y, z), (y < 0 ? Blocks.STONE : Blocks.AIR).getDefaultState(), FLAGS);
    }

    private static ActionResult useOnTop(PlayerEntity player, ItemStack stack, BlockPos support) {
        player.setStackInHand(Hand.MAIN_HAND, stack);
        return stack.useOnBlock(new ItemUsageContext(
                player,
                Hand.MAIN_HAND,
                new BlockHitResult(Vec3d.ofCenter(support).add(0, .5, 0), Direction.UP, support, false)));
    }

    private static int drops(TestContext context, BlockPos core, RiverkeeperStructureBlock block) {
        return context
                .getWorld()
                .getEntitiesByClass(
                        ItemEntity.class,
                        new Box(core).expand(5),
                        entity -> entity.isAlive() && entity.getStack().isOf(block.asItem()))
                .stream()
                .mapToInt(entity -> entity.getStack().getCount())
                .sum();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_rotation",
            skyAccess = true,
            tickLimit = 40)
    public void bridgeAndHideHaveRealLocalPartsWalkableEntrancesAndOpenViewingSlitsInAllFacings(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        int number = 0;
        for (RiverkeeperStructureBlock block :
                List.of(RiverkeeperBuildings.FOOTBRIDGE, RiverkeeperBuildings.VIEWING_HIDE))
            for (Direction facing : Direction.Type.HORIZONTAL) {
                BlockPos core =
                        context.getAbsolutePos(new BlockPos(8 + (number % 4) * 10, 4, 10 + (number++ / 4) * 16));
                site(context, core);
                context.assertTrue(
                        block.placeStructure(world, core, facing, null), "Every clear rotated footprint places");
                for (int part = 0; part < block.layout().size(); part++) {
                    BlockPos pos = core.add(block.layout().offset(part, facing));
                    BlockState state = world.getBlockState(pos);
                    context.assertTrue(
                            block.matches(state, part, facing)
                                    && block.corePos(state, pos).equals(core),
                            "A real saved part resolves to its own core");
                    for (Box box : state.getCollisionShape(world, pos).getBoundingBoxes())
                        context.assertTrue(
                                box.minX >= 0
                                        && box.maxX <= 1
                                        && box.minY >= 0
                                        && box.maxY <= 1
                                        && box.minZ >= 0
                                        && box.maxZ <= 1,
                                "No collision reaches outside its owned block");
                }
                Vec3d center = Vec3d.of(core).add(.5, 1, .5), axis = Vec3d.of(facing.getVector());
                for (int step = 0; step <= 48; step++) {
                    player.setPosition(center.add(axis.multiply(2.4 - step * .05)));
                    context.assertTrue(
                            world.isSpaceEmpty(player),
                            "A standing player's actual body fits through the " + facing + " entrance");
                }
                if (block instanceof ViewingHideBlock) {
                    context.assertTrue(
                            world.getBlockState(core.up()).isAir()
                                    && world.getBlockState(core.up(2)).isAir(),
                            "The room's interior is usable air, with no invisible reserved block");
                    Vec3d eye = center.add(0, 1.62, 0);
                    for (Direction direction : Direction.Type.HORIZONTAL) {
                        var result = world.raycast(new RaycastContext(
                                eye,
                                eye.add(Vec3d.of(direction.getVector()).multiply(2)),
                                RaycastContext.ShapeType.VISUAL,
                                RaycastContext.FluidHandling.NONE,
                                ShapeContext.absent()));
                        context.assertTrue(
                                result.getType() == HitResult.Type.MISS,
                                "The doorway and three real viewing slits preserve the camera sightline");
                    }
                }
            }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_bridge_start",
            skyAccess = true,
            tickLimit = 40)
    public void aFootbridgeStartsAtTheAimedBlockAndRunsAwayFromThePlayer(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        var bridge = RiverkeeperBuildings.FOOTBRIDGE;
        int number = 0;
        for (Direction looking : Direction.Type.HORIZONTAL) {
            BlockPos aimed = context.getAbsolutePos(new BlockPos(10 + (number % 2) * 20, 4, 10 + (number++ / 2) * 20));
            site(context, aimed.offset(looking));
            player.setPosition(Vec3d.ofCenter(aimed.offset(looking, -4)));
            player.setYaw(looking.asRotation());
            ItemStack stack = new ItemStack(bridge, 1);
            context.assertTrue(useOnTop(player, stack, aimed.down()).isAccepted(), "The bridge places");
            for (int n = 0; n < 3; n++)
                context.assertTrue(
                        world.getBlockState(aimed.offset(looking, n)).isOf(bridge)
                                && world.getBlockState(aimed.offset(looking, n).up())
                                        .isOf(bridge),
                        "Looking " + looking + ", the deck and rails start at the aimed block and run away");
            context.assertTrue(
                    world.getBlockState(aimed.offset(looking, -1)).isAir(), "Nothing lands behind the aimed block");
        }
        context.complete();
    }

    private static ActionResult use(PlayerEntity player, ItemStack stack, BlockPos block, Vec3d hit, Direction face) {
        player.setStackInHand(Hand.MAIN_HAND, stack);
        return stack.useOnBlock(
                new ItemUsageContext(player, Hand.MAIN_HAND, new BlockHitResult(hit, face, block, false)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_railing",
            skyAccess = true,
            tickLimit = 40)
    public void railingsRunAlongTheAimedEdgeTurnCornersAndCarryTheirLineOn(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        var railing = RiverkeeperBuildings.RAILING;
        BlockPos deck = context.getAbsolutePos(new BlockPos(20, 3, 20));
        site(context, deck.up());
        world.setBlockState(deck, RiverkeeperBuildings.BOARDWALK.getDefaultState(), FLAGS);
        world.setBlockState(deck.east(), RiverkeeperBuildings.BOARDWALK.getDefaultState(), FLAGS);
        BlockPos a = deck.up();
        player.setPosition(Vec3d.ofBottomCenter(a.south(3)));
        player.setYaw(Direction.NORTH.asRotation());
        ItemStack stack = new ItemStack(railing, 8);

        // Aimed near the deck's north edge, the rail goes along that edge.
        context.assertTrue(
                use(player, stack, deck, Vec3d.of(deck).add(.5, 1, .1), Direction.UP)
                        .isAccepted(),
                "A railing places on a walkway");
        BlockState placed = world.getBlockState(a);
        context.assertTrue(
                placed.isOf(railing)
                        && placed.get(RiverkeeperRailingBlock.NORTH)
                        && RiverkeeperRailingBlock.sides(placed) == 1,
                "It runs along the aimed edge");
        context.assertTrue(stack.getCount() == 7, "One rail costs one railing");
        double top = placed.getCollisionShape(world, a).getMax(Direction.Axis.Y);
        context.assertTrue(
                top >= 1.5 && placed.getOutlineShape(world, a).getMax(Direction.Axis.Y) <= .76,
                "It looks three quarters of a block tall but cannot be jumped over, like a fence");

        // Aimed inside the same block near its east edge, a second rail turns the corner.
        context.assertTrue(
                use(player, stack, a, Vec3d.of(a).add(.95, .69, .5), Direction.UP)
                        .isAccepted(),
                "A second rail goes into the same block");
        placed = world.getBlockState(a);
        context.assertTrue(
                placed.get(RiverkeeperRailingBlock.NORTH)
                        && placed.get(RiverkeeperRailingBlock.EAST)
                        && RiverkeeperRailingBlock.sides(placed) == 2,
                "One block holds rails on two sides for a corner");

        // Aimed at the end of the north rail, the next block carries the same line on.
        context.assertTrue(
                use(player, stack, a, Vec3d.of(a).add(1, .5, .03), Direction.EAST)
                        .isAccepted(),
                "Building on from a railing's end places into the next block");
        BlockState next = world.getBlockState(a.east());
        context.assertTrue(
                next.isOf(railing)
                        && next.get(RiverkeeperRailingBlock.NORTH)
                        && RiverkeeperRailingBlock.sides(next) == 1,
                "The next block continues the north rail rather than turning");
        context.assertTrue(stack.getCount() == 5, "Three rails cost three railings");

        world.breakBlock(a, true);
        int dropped = world
                .getEntitiesByClass(ItemEntity.class, new Box(a).expand(2), item -> item.getStack()
                        .isOf(railing.asItem()))
                .stream()
                .mapToInt(item -> item.getStack().getCount())
                .sum();
        context.assertTrue(dropped == 2, "Breaking a corner gives both rails back: " + dropped);
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_placement",
            skyAccess = true,
            tickLimit = 40)
    public void realItemPlacementRejectsOccupiedCellsWithoutConsumingAndConsumesOneForTheWholeHide(
            TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core);
        player.setPosition(Vec3d.ofCenter(core.south(5)));
        player.setYaw(0);
        var hide = RiverkeeperBuildings.VIEWING_HIDE;
        BlockPos occupied = core.add(-1, 2, 1);
        world.setBlockState(occupied, Blocks.CHEST.getDefaultState(), FLAGS);
        ItemStack stack = new ItemStack(hide, 2);
        context.assertFalse(
                useOnTop(player, stack, core.down()).isAccepted(),
                "A chest in any companion cell vetoes the complete item placement");
        context.assertTrue(
                stack.getCount() == 2
                        && world.getBlockState(core).isAir()
                        && world.getBlockState(occupied).isOf(Blocks.CHEST),
                "A rejected placement consumes nothing and preserves the exact obstacle");
        for (int part = 0; part < hide.layout().size(); part++)
            context.assertFalse(
                    world.getBlockState(core.add(hide.layout().offset(part, Direction.NORTH)))
                            .isOf(hide),
                    "Failure leaves no partial pieces");
        world.setBlockState(occupied, Blocks.AIR.getDefaultState(), FLAGS);
        for (BlockPos obstruction :
                List.of(core.up(), core.up(2), core.north().up(), core.north().up(2))) {
            world.setBlockState(obstruction, Blocks.STONE.getDefaultState(), FLAGS);
            context.assertFalse(
                    useOnTop(player, stack, core.down()).isAccepted(),
                    "Existing interior and doorway blocks also prevent an unusable enclosure");
            context.assertTrue(
                    stack.getCount() == 2 && world.getBlockState(obstruction).isOf(Blocks.STONE),
                    "The unowned interior obstruction remains intact and costs no item");
            world.setBlockState(obstruction, Blocks.AIR.getDefaultState(), FLAGS);
        }
        context.assertTrue(
                useOnTop(player, stack, core.down()).isAccepted() && stack.getCount() == 1,
                "One real item places the complete hide and consumes exactly one");
        for (int part = 0; part < hide.layout().size(); part++)
            context.assertTrue(
                    hide.matches(
                            world.getBlockState(core.add(hide.layout().offset(part, Direction.NORTH))),
                            part,
                            Direction.NORTH),
                    "The BlockItem installed every real part");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_entity_clearance",
            skyAccess = true,
            tickLimit = 40)
    public void occupiedAnimalBodiesPreventPlacementAndAnExistingNeighborStructureCannotBeAdopted(TestContext context) {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(18, 4, 20));
        site(context, core);
        var pig = EntityType.PIG.create(world);
        pig.setPosition(Vec3d.of(core).add(.5, .5, .5));
        world.spawnEntity(pig);
        context.assertFalse(
                RiverkeeperBuildings.FOOTBRIDGE.placeStructure(world, core, Direction.NORTH, null),
                "The deck cannot intersect a living body");
        context.assertTrue(world.getBlockState(core).isAir(), "A body collision produces no partial placement");
        pig.discard();
        var hide = RiverkeeperBuildings.VIEWING_HIDE;
        context.assertTrue(
                hide.placeStructure(world, core, Direction.NORTH, null), "The first hide has its own footprint");
        context.assertFalse(
                hide.placeStructure(world, core.east(2), Direction.NORTH, null),
                "A new structure cannot adopt overlapping existing parts");
        BlockPos other = core.east(3);
        context.assertTrue(
                hide.placeStructure(world, other, Direction.NORTH, null),
                "Touching but disjoint structures can be built beside each other");
        world.setBlockState(core.up(), Blocks.CHEST.getDefaultState(), FLAGS);
        BlockPos replaced = core.add(-1, 1, 1);
        world.setBlockState(replaced, Blocks.GOLD_BLOCK.getDefaultState(), FLAGS);
        context.assertTrue(
                world.getBlockState(replaced).isOf(Blocks.GOLD_BLOCK)
                        && !world.getBlockState(core).isOf(hide),
                "Dismantling preserves the player's replacement block");
        context.assertTrue(
                world.getBlockState(core.up()).isOf(Blocks.CHEST),
                "An unowned chest placed inside the finished room is never erased by demolition");
        for (int part = 0; part < hide.layout().size(); part++)
            context.assertTrue(
                    hide.matches(
                            world.getBlockState(other.add(hide.layout().offset(part, Direction.NORTH))),
                            part,
                            Direction.NORTH),
                    "The adjacent independent structure survives unchanged");
        context.assertTrue(drops(context, core, hide) == 1, "Only the replaced structure drops one item");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_drops",
            skyAccess = true,
            tickLimit = 40)
    public void everyBridgeAndHidePartCanBeBrokenAndEachReturnsExactlyOneItemAndItsOriginalWater(TestContext context) {
        var world = context.getWorld();
        int tested = 0;
        for (RiverkeeperStructureBlock block :
                List.of(RiverkeeperBuildings.FOOTBRIDGE, RiverkeeperBuildings.VIEWING_HIDE)) {
            BlockPos core = context.getAbsolutePos(new BlockPos(block instanceof ViewingHideBlock ? 30 : 12, 4, 20));
            site(context, core);
            for (int broken = 0; broken < block.layout().size(); broken++) {
                for (int part = 0; part < block.layout().size(); part++) {
                    BlockPos pos = core.add(block.layout().offset(part, Direction.WEST));
                    world.setBlockState(pos, (part % 2 == 0 ? Blocks.WATER : Blocks.AIR).getDefaultState(), FLAGS);
                }
                int before = drops(context, core, block);
                context.assertTrue(
                        block.placeStructure(world, core, Direction.WEST, null),
                        "A mixed wet/dry footprint places safely");
                context.assertTrue(
                        world.breakBlock(core.add(block.layout().offset(broken, Direction.WEST)), true),
                        "Every visible companion is actually breakable");
                context.assertTrue(
                        drops(context, core, block) == before + 1,
                        "Breaking part " + broken + " returns exactly one complete item");
                for (int part = 0; part < block.layout().size(); part++) {
                    BlockPos pos = core.add(block.layout().offset(part, Direction.WEST));
                    context.assertTrue(
                            part % 2 == 0
                                    ? world.getBlockState(pos).isOf(Blocks.WATER)
                                    : world.getBlockState(pos).isAir(),
                            "Demolition restores each original source-water or air cell");
                }
                tested++;
            }
        }
        System.out.println("RR_RIVERKEEPER_TEARDOWN parts=" + tested + " oneItemPerStructure=true waterPreserved=true");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_creative_demolition",
            skyAccess = true,
            tickLimit = 40)
    public void creativeBreakingAnUpperCompanionRemovesTheStructureWithoutFreeItems(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.CREATIVE);
        var bridge = RiverkeeperBuildings.FOOTBRIDGE;
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core);
        context.assertTrue(
                bridge.placeStructure(world, core, Direction.EAST, null),
                "A complete bridge exists before creative breaking");
        BlockPos target = core.add(bridge.layout().offset(4, Direction.EAST));
        var state = world.getBlockState(target);
        bridge.onBreak(world, target, state, player);
        world.setBlockState(target, Blocks.AIR.getDefaultState(), FLAGS);
        context.assertTrue(drops(context, core, bridge) == 0, "Creative companion breaking never yields a free bridge");
        for (int part = 0; part < bridge.layout().size(); part++)
            context.assertFalse(
                    world.getBlockState(core.add(bridge.layout().offset(part, Direction.EAST)))
                            .isOf(bridge),
                    "Creative demolition removes all owned pieces");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_saved_parts",
            skyAccess = true,
            tickLimit = 40)
    public void savedRotatedWaterloggedPartsRecoverWithoutDuplicateItemsOrReassembly(TestContext context) {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core);
        var hide = RiverkeeperBuildings.VIEWING_HIDE;
        world.setBlockState(core, Blocks.WATER.getDefaultState(), FLAGS);
        context.assertTrue(
                hide.placeStructure(world, core, Direction.SOUTH, null), "The original saved hide is assembled");
        List<NbtCompound> saved = new ArrayList<>();
        for (int part = 0; part < hide.layout().size(); part++)
            saved.add(NbtHelper.fromBlockState(
                    world.getBlockState(core.add(hide.layout().offset(part, Direction.SOUTH)))));
        world.breakBlock(core, false);
        for (int part = 0; part < hide.layout().size(); part++)
            world.setBlockState(
                    core.add(hide.layout().offset(part, Direction.SOUTH)),
                    NbtHelper.toBlockState(
                            world.getRegistryManager().getWrapperOrThrow(RegistryKeys.BLOCK), saved.get(part)),
                    FLAGS);
        for (int part = 0; part < hide.layout().size(); part++) {
            BlockPos pos = core.add(hide.layout().offset(part, Direction.SOUTH));
            hide.validateLoadedStructure(world, pos, world.getBlockState(pos));
            context.assertTrue(
                    hide.matches(world.getBlockState(pos), part, Direction.SOUTH),
                    "Reloaded state retains its exact part and orientation");
        }
        context.assertTrue(
                world.getFluidState(core).isIn(FluidTags.WATER) && drops(context, core, hide) == 0,
                "Recovery preserves water without duplicating a structure item");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_chunk_safety",
            skyAccess = true,
            tickLimit = 40)
    public void footprintChecksPlacementAndDemolitionDoNotLoadTheAdjacentChunk(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        int cx = (origin.getX() >> 4) + 720, cz = (origin.getZ() >> 4) + 720;
        world.getChunk(cx, cz);
        BlockPos edge = new BlockPos((cx << 4) + 15, 100, (cz << 4) + 8);
        var hide = RiverkeeperBuildings.VIEWING_HIDE;
        context.assertTrue(world.getChunkManager().getWorldChunk(cx + 1, cz) == null, "The neighbor starts absent");
        context.assertFalse(
                hide.placeStructure(world, edge, Direction.NORTH, null),
                "A footprint crossing the absent chunk is rejected");
        context.assertTrue(
                world.getChunkManager().getWorldChunk(cx + 1, cz) == null
                        && world.getBlockState(edge).isAir(),
                "Preflight neither loads the neighbor nor places a partial root");
        BlockPos inside = edge.west();
        context.assertTrue(
                hide.placeStructure(world, inside, Direction.NORTH, null),
                "A fully loaded footprint right beside the edge can be built");
        context.assertTrue(
                world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                "Part notifications never fetch the unloaded neighbor");
        world.setBlockState(inside, Blocks.AIR.getDefaultState(), FLAGS);
        context.assertTrue(
                world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                "Own teardown also leaves the neighbor absent");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_deferred_demolition",
            skyAccess = true,
            tickLimit = 40)
    public void removingACompanionWithAnUnloadedCoreSavesOneDeferredDismantleAndRetiresItOnRecovery(
            TestContext context) {
        var world = context.getWorld();
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        int cx = (origin.getX() >> 4) + 736, cz = (origin.getZ() >> 4) + 736;
        world.getChunk(cx, cz);
        var bridge = RiverkeeperBuildings.FOOTBRIDGE;
        BlockPos core = new BlockPos((cx + 1) << 4, 100, (cz << 4) + 8);
        Direction facing = Direction.EAST;
        int part = 2;
        BlockPos piece = core.add(bridge.layout().offset(part, facing));
        context.assertTrue(
                piece.getX() == core.getX() - 1 && world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                "Only the companion's fixture chunk exists");
        world.setBlockState(
                piece,
                bridge.getDefaultState()
                        .with(RiverkeeperStructureBlock.FACING, facing)
                        .with(bridge.partProperty(), part),
                FLAGS);
        world.setBlockState(piece, Blocks.AIR.getDefaultState(), FLAGS);
        var data = RiverkeeperStructureState.get(world);
        var request = data.pending.get(core.asLong());
        context.assertTrue(
                world.getChunkManager().getWorldChunk(cx + 1, cz) == null && request != null && request.drop(),
                "Removal preserves a one-drop intention without loading the owning chunk");
        var restored = RiverkeeperStructureState.readNbt(
                data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
        context.assertTrue(
                request.equals(restored.pending.get(core.asLong())),
                "The exact block, facing and drop intention survive persistent NBT");
        // The fixture explicitly loads the owner after the production no-load assertions.
        world.getChunk(cx + 1, cz);
        world.setBlockState(core, bridge.getDefaultState().with(RiverkeeperStructureBlock.FACING, facing), FLAGS);
        bridge.validateLoadedStructure(world, core, world.getBlockState(core));
        context.assertTrue(
                world.getBlockState(core).isAir() && !data.pending.containsKey(core.asLong()),
                "Recovery dismantles the original core once and retires the durable request");
        bridge.validateLoadedStructure(world, core, world.getBlockState(core));
        context.assertTrue(
                !data.pending.containsKey(core.asLong()),
                "Repeated recovery cannot recreate an already-consumed request");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_quiet_observation",
            skyAccess = true,
            tickLimit = 40)
    public void onlyACrouchingPlayerInsideARealCompleteHideReceivesQuietObservation(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core);
        context.assertTrue(
                RiverkeeperBuildings.VIEWING_HIDE.placeStructure(world, core, Direction.WEST, null),
                "The observation fixture is a real hide");
        player.setPosition(Vec3d.of(core).add(.5, 1, .5));
        player.setSneaking(false);
        context.assertFalse(
                ViewingHideBlock.isQuietlyWatchingFromHide(player),
                "Standing inside does not hide a conspicuous player");
        player.setSneaking(true);
        context.assertTrue(
                ViewingHideBlock.isQuietlyWatchingFromHide(player),
                "Crouching inside the room enables quiet observation");
        player.setPosition(Vec3d.of(core).add(3, 1, .5));
        context.assertFalse(
                ViewingHideBlock.isQuietlyWatchingFromHide(player),
                "Crouching nearby outside is not a global stealth effect");
        player.setPosition(Vec3d.of(core).add(.5, 4, .5));
        context.assertFalse(
                ViewingHideBlock.isQuietlyWatchingFromHide(player),
                "A player on the roof is not sheltered by the hide");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_signs",
            skyAccess = true,
            tickLimit = 40)
    public void markerSignsUseRealVanillaEditableTextEntitiesAndSaveBothSidesDyeGlowAndWax(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, pos);
        for (Block block : List.of(RiverkeeperBuildings.MARKER_SIGN, RiverkeeperBuildings.WALL_MARKER_SIGN)) {
            world.setBlockState(pos, block.getDefaultState(), FLAGS);
            context.assertTrue(
                    world.getBlockEntity(pos) instanceof SignBlockEntity
                            && BlockEntityType.SIGN.supports(block.getDefaultState()),
                    "Both marker placements use the supported vanilla editable sign entity");
            var sign = (SignBlockEntity) world.getBlockEntity(pos);
            sign.setText(
                    new SignText()
                            .withMessage(0, Text.literal("Kingfisher Bend"))
                            .withColor(DyeColor.CYAN)
                            .withGlowing(true),
                    true);
            sign.setText(new SignText().withMessage(0, Text.literal("Quiet please")), false);
            sign.setWaxed(true);
            var copy = (SignBlockEntity) BlockEntity.createFromNbt(
                    pos,
                    world.getBlockState(pos),
                    sign.createNbtWithIdentifyingData(world.getRegistryManager()),
                    world.getRegistryManager());
            context.assertTrue(
                    copy != null
                            && copy.getText(true)
                                    .getMessage(0, false)
                                    .getString()
                                    .equals("Kingfisher Bend")
                            && copy.getText(false)
                                    .getMessage(0, false)
                                    .getString()
                                    .equals("Quiet please")
                            && copy.getText(true).getColor() == DyeColor.CYAN
                            && copy.getText(true).isGlowing()
                            && copy.isWaxed(),
                    "Vanilla text on both sides, dye, glow and wax survive save/load");
            int before = world
                    .getEntitiesByClass(
                            ItemEntity.class,
                            new Box(pos).expand(3),
                            entity -> entity.isAlive() && entity.getStack().isOf(RiverkeeperBuildings.MARKER_SIGN_ITEM))
                    .stream()
                    .mapToInt(entity -> entity.getStack().getCount())
                    .sum();
            world.breakBlock(pos, true);
            int after = world
                    .getEntitiesByClass(
                            ItemEntity.class,
                            new Box(pos).expand(3),
                            entity -> entity.isAlive() && entity.getStack().isOf(RiverkeeperBuildings.MARKER_SIGN_ITEM))
                    .stream()
                    .mapToInt(entity -> entity.getStack().getCount())
                    .sum();
            context.assertTrue(
                    after == before + 1,
                    "Both standing and wall marker signs return this collection's sign, never a vanilla oak sign");
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_small_pieces",
            skyAccess = true,
            tickLimit = 40)
    public void boardwalkStepsAreGentleWaterloggedAndBasketsKeepPlantsAboveTheirCollisionWhileLanternsLightBothWays(
            TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, pos);
        var steps = RiverkeeperBuildings.BOARDWALK_STEPS
                .getDefaultState()
                .with(RiverkeeperBoardwalkBlock.WATERLOGGED, true);
        world.setBlockState(pos, steps, FLAGS);
        var shape = steps.getCollisionShape(world, pos);
        double previous = 0;
        for (int n = 0; n < 4; n++) {
            double z = (n + .5) / 4;
            double top = shape.getBoundingBoxes().stream()
                    .filter(box -> z >= box.minZ && z < box.maxZ)
                    .mapToDouble(box -> box.maxY)
                    .max()
                    .orElseThrow();
            context.assertTrue(Math.abs(top - previous - .25) < .001, "Each stair tread rises only a quarter block");
            previous = top;
        }
        world.breakBlock(pos, true);
        context.assertTrue(
                world.getFluidState(pos).isIn(FluidTags.WATER), "Harvesting a deck preserves its source water");
        var basket = RiverkeeperBuildings.HABITAT_BASKET
                .getDefaultState()
                .with(RiverkeeperHabitatBasketBlock.WATERLOGGED, true);
        world.setBlockState(pos, basket, FLAGS);
        context.assertTrue(
                basket.getCollisionShape(world, pos).getMax(Direction.Axis.Y) == .625
                        && basket.getOutlineShape(world, pos).getMax(Direction.Axis.Y) == 1,
                "Plants are selectable but don't turn the whole basket into a solid cube");
        world.breakBlock(pos, true);
        context.assertTrue(
                world.getFluidState(pos).isIn(FluidTags.WATER), "Planted basket harvesting leaves the water intact");
        for (boolean hanging : new boolean[] {false, true}) {
            var lantern = RiverkeeperBuildings.LANTERN
                    .getDefaultState()
                    .with(LanternBlock.HANGING, hanging)
                    .with(LanternBlock.WATERLOGGED, true);
            context.assertTrue(
                    lantern.getLuminance() == 12 && lantern.getFluidState().isIn(FluidTags.WATER),
                    "Hanging and standing lanterns provide warm level-12 light and retain water");
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "riverkeeper_basket_support",
            skyAccess = true,
            tickLimit = 40)
    public void removingWetOrDryBasketSupportReturnsOneBasketAndPreservesTheWater(TestContext context) {
        var world = context.getWorld();
        int n = 0;
        for (boolean waterlogged : new boolean[] {false, true}) {
            BlockPos pos = context.getAbsolutePos(new BlockPos(12 + n++ * 16, 4, 20));
            site(context, pos);
            world.setBlockState(
                    pos,
                    RiverkeeperBuildings.HABITAT_BASKET
                            .getDefaultState()
                            .with(RiverkeeperHabitatBasketBlock.WATERLOGGED, waterlogged),
                    FLAGS);
            world.breakBlock(pos.down(), true);
            int count = world
                    .getEntitiesByClass(
                            ItemEntity.class,
                            new Box(pos).expand(3),
                            entity -> entity.isAlive()
                                    && entity.getStack().isOf(RiverkeeperBuildings.HABITAT_BASKET.asItem()))
                    .stream()
                    .mapToInt(entity -> entity.getStack().getCount())
                    .sum();
            context.assertTrue(
                    count == 1, "Losing support must return the purchased basket exactly once, wet=" + waterlogged);
            context.assertTrue(
                    waterlogged
                            ? world.getBlockState(pos).isOf(Blocks.WATER)
                            : world.getBlockState(pos).isAir(),
                    "The supported basket restores its exact fluid when it falls");
        }
        context.complete();
    }
}
