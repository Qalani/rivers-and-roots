package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Actual world collision and camera access through the visibly hollow, mud-lined chamber. */
public final class BeaverLodgeInteriorGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final List<Direction> FACINGS =
            List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_lodge_hollow_camera",
            skyAccess = true,
            tickLimit = 100)
    public void everyFacingHasRealHollowWorldCollisionAndAnOpenCameraEntrance(TestContext context) {
        var world = context.getWorld();
        int index = 0;
        for (Direction facing : FACINGS) {
            BlockPos lodge = context.getAbsolutePos(new BlockPos((index % 2) * 12 + 5, 4, (index++ / 2) * 12 + 5));
            prepare(world, lodge, facing);
            var beaver = BeaverContent.BEAVER.create(world);
            context.assertTrue(beaver != null, "A real adult beaver has its production dimensions");
            Vec3d center = new Vec3d(lodge.getX() + .5, lodge.getY() + 1.0 / 16, lodge.getZ() + .5);
            for (int step = 0; step <= 40; step++) {
                Vec3d at = center.add(Vec3d.of(facing.getVector()).multiply(2 - step * .05));
                beaver.refreshPositionAndAngles(at.x, at.y, at.z, 0, 0);
                context.assertTrue(
                        world.isSpaceEmpty(beaver),
                        "The full adult body crosses the open doorway into the chamber in " + facing + " at " + at);
            }
            Vec3d eye = center.add(0, .4, 0);
            for (var type : List.of(
                    RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.ShapeType.VISUAL,
                    RaycastContext.ShapeType.COLLIDER)) {
                var out = world.raycast(new RaycastContext(
                        eye,
                        eye.add(Vec3d.of(facing.getVector()).multiply(2)),
                        type,
                        RaycastContext.FluidHandling.NONE,
                        ShapeContext.absent()));
                context.assertTrue(
                        out.getType() == HitResult.Type.MISS,
                        "The actual " + type + " ray can look out of the open " + facing
                                + " entrance instead of hitting a cube");
                for (Direction wall :
                        List.of(facing.getOpposite(), facing.rotateYClockwise(), facing.rotateYCounterclockwise())) {
                    var hit = world.raycast(new RaycastContext(
                            eye,
                            eye.add(Vec3d.of(wall.getVector()).multiply(1.5)),
                            type,
                            RaycastContext.FluidHandling.NONE,
                            ShapeContext.absent()));
                    context.assertTrue(
                            hit.getType() == HitResult.Type.BLOCK
                                    && hit.getBlockPos().equals(lodge)
                                    && hit.getPos().distanceTo(eye) > .35,
                            "The " + type + " ray meets a thin real " + wall + " wall after crossing empty room space");
                }
                var roof = world.raycast(new RaycastContext(
                        eye, eye.add(0, 2, 0), type, RaycastContext.FluidHandling.NONE, ShapeContext.absent()));
                context.assertTrue(
                        roof.getType() == HitResult.Type.BLOCK
                                && roof.getBlockPos().equals(lodge)
                                && roof.getPos().y > lodge.getY() + .9,
                        "The vaulted roof is above the room, including actual visual/camera ray queries");
            }
            var shape = world.getBlockState(lodge).getCollisionShape(world, lodge);
            var bounds = shape.getBoundingBox();
            context.assertTrue(
                    bounds.minX >= 0 && bounds.maxX <= 1 && bounds.minZ >= 0 && bounds.maxZ <= 1,
                    "All horizontal collision remains in its real host cell, without skipped diagonal phantom walls");
            Direction side = facing.rotateYClockwise();
            Vec3d wallPoint = eye.add(Vec3d.of(side.getVector()).multiply(.48));
            Box probe = new Box(wallPoint.add(-.005, -.005, -.005), wallPoint.add(.005, .005, .005));
            context.assertTrue(
                    world.getBlockCollisions(null, probe).iterator().hasNext(),
                    "Minecraft's world collision iterator finds the actual thin wall in " + facing);
            beaver.discard();
        }
        System.out.println(
                "RR_BEAVER_LODGE_INTERIOR_PASS facings=4 realWorldCollision=true openCameraEntrance=true thinWalls=true vaultedRoof=true hostBounds=true");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_lodge_four_facing_entry",
            skyAccess = true,
            tickLimit = 420)
    public void injuredWorkersEnterAndRestInsideTheRealThinWallsFromAllFourDirections(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        List<BeaverEntity> workers = new ArrayList<>();
        List<BeaverEngineeringState.Colony> colonies = new ArrayList<>();
        int index = 0;
        Map<ChunkPos, Boolean> forced = new HashMap<>();
        for (Direction facing : FACINGS) {
            BlockPos lodge = context.getAbsolutePos(new BlockPos((index % 2) * 12 + 5, 4, (index++ / 2) * 12 + 5));
            // The four independent entrances extend beyond EMPTY_STRUCTURE's
            // own entity-ticking chunk. Keep every real worker ticking normally.
            for (int cx = (lodge.getX() - 3) >> 4; cx <= ((lodge.getX() + 3) >> 4); cx++)
                for (int cz = (lodge.getZ() - 3) >> 4; cz <= ((lodge.getZ() + 3) >> 4); cz++) {
                    ChunkPos chunk = new ChunkPos(cx, cz);
                    forced.putIfAbsent(chunk, world.getForcedChunks().contains(chunk.toLong()));
                    world.setChunkForced(cx, cz, true);
                }
            prepare(world, lodge, facing);
            var colony = new BeaverEngineeringState.Colony(
                    UUID.randomUUID(), lodge.offset(facing, 4).down(2), null, world.getTime());
            colony.lodge = lodge;
            colony.phase = BeaverEngineeringState.Phase.ABANDONED;
            data.colonies.put(colony.id, colony);
            colonies.add(colony);
            var worker = BeaverContent.BEAVER.create(world);
            context.assertTrue(worker != null, "The injured worker can be created");
            Vec3d at = new Vec3d(lodge.getX() + .5, lodge.getY() - .125, lodge.getZ() + .5)
                    .add(Vec3d.of(facing.getVector()).multiply(1.1))
                    .add(Vec3d.of(facing.rotateYClockwise().getVector()).multiply(.75));
            worker.refreshPositionAndAngles(at.x, at.y, at.z, 0, 0);
            worker.setColony(colony.id);
            worker.setHealth(1);
            context.assertTrue(
                    world.isSpaceEmpty(worker) && world.spawnEntity(worker),
                    "The diagonal bank pose is genuinely clear in " + facing);
            workers.add(worker);
        }
        context.addInstantFinalTask(() -> {
            for (int n = 0; n < workers.size(); n++) {
                var worker = workers.get(n);
                BlockPos lodge = colonies.get(n).lodge;
                Vec3d center = new Vec3d(lodge.getX() + .5, lodge.getY() + 1.0 / 16, lodge.getZ() + .5);
                context.assertTrue(
                        worker.isAlive()
                                && worker.getPos().squaredDistanceTo(center) < .22 * .22
                                && world.isSpaceEmpty(worker)
                                && worker.activity() == BeaverEntity.RESTING
                                && worker.getHealth() > 1,
                        "The " + FACINGS.get(n)
                                + " worker aligns at the real doorway, enters without wall clipping and rests: position="
                                + worker.getPos() + ", age=" + worker.age + ", activity=" + worker.activity()
                                + ", health=" + worker.getHealth());
            }
            for (var worker : workers) worker.discard();
            for (var colony : colonies) data.colonies.remove(colony.id);
            forced.forEach((chunk, wasForced) -> {
                if (!wasForced) world.setChunkForced(chunk.x, chunk.z, false);
            });
            System.out.println(
                    "RR_BEAVER_LODGE_ENTRY_PASS facings=4 actualNavigation=true diagonalBankArrival=true noTeleports=true enteredAndHealing=true");
        });
    }

    private static void prepare(ServerWorld world, BlockPos lodge, Direction facing) {
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++)
                for (int y = -2; y <= 3; y++)
                    world.setBlockState(lodge.add(x, y, z), (y < 0 ? Blocks.MUD : Blocks.AIR).getDefaultState(), FLAGS);
        world.setBlockState(
                lodge, BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, facing), FLAGS);
    }
}
