package dev.riversandroots.nesting;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronPopulation;
import dev.riversandroots.entity.ModEntities;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Loaded-time incubation with parent attendance, persistent ownership and local population caps. */
public final class HeronNestBlockEntity extends BlockEntity {
    private int incubationTicks;

    @Nullable
    private UUID firstParent;

    @Nullable
    private UUID secondParent;

    public HeronNestBlockEntity(BlockPos pos, BlockState state) {
        super(Nesting.NEST_ENTITY, pos, state);
    }

    public int getIncubationTicks() {
        return incubationTicks;
    }

    public int getIncubationPercent() {
        return Math.min(100, incubationTicks * 100 / Math.max(1, Nesting.hatchTicks()));
    }

    public boolean isParent(HeronEntity bird) {
        return bird.getUuid().equals(firstParent) || bird.getUuid().equals(secondParent);
    }

    public boolean layClutch(HeronEntity first, HeronEntity second) {
        if (!(world instanceof ServerWorld server)
                || !Nesting.enabled()
                || first == second
                || first.isBaby()
                || second.isBaby()
                || !first.isAlive()
                || !second.isAlive()
                || getCachedState().get(HeronNestBlock.EGGS) != 0
                || !Nesting.validSite(world, pos)
                || Nesting.hasChicks(server, pos)
                || !HeronPopulation.canAdd(server, pos)) return false;
        // A clutch is sized to the room left, in the chunk and along the river around it.
        int clutch = Math.min(
                2,
                Math.min(
                        HeronPopulation.MAX_PER_CHUNK
                                - HeronPopulation.inChunk(server, pos).size(),
                        HeronPopulation.neighbourhoodCap() - HeronPopulation.nearby(server, pos)));
        if (clutch <= 0) return false;
        firstParent = first.getUuid();
        secondParent = second.getUuid();
        incubationTicks = 0;
        first.claimNest(pos);
        second.claimNest(pos);
        world.setBlockState(
                pos,
                getCachedState().with(HeronNestBlock.EGGS, clutch).with(HeronNestBlock.HATCH, 0),
                Block.NOTIFY_ALL);
        markDirty();
        server.spawnParticles(
                ParticleTypes.HEART, pos.getX() + .5, pos.getY() + .7, pos.getZ() + .5, 4, .3, .2, .3, .01);
        world.playSound(null, pos, SoundEvents.ENTITY_CHICKEN_EGG, SoundCategory.NEUTRAL, .45F, .8F);
        return true;
    }

    public static void tick(World world, BlockPos pos, BlockState state, HeronNestBlockEntity nest) {
        if (!(world instanceof ServerWorld server)
                || !Nesting.enabled()
                || state.get(HeronNestBlock.EGGS) == 0
                || world.getTime() % 20 != 0
                || !Nesting.validSite(world, pos)) return;
        boolean attended = !world.getEntitiesByClass(
                        HeronEntity.class,
                        new Box(pos).expand(6, 4, 6),
                        bird -> bird.isAlive()
                                && !bird.isBaby()
                                && !bird.isFlying()
                                && (nest.isParent(bird) || nest.firstParent == null && nest.secondParent == null))
                .isEmpty();
        if (!attended) return;
        int needed = Math.max(20, Nesting.hatchTicks());
        nest.incubationTicks = Math.min(needed, nest.incubationTicks + 20);
        int stage = Math.min(2, nest.incubationTicks * 3 / needed);
        if (state.get(HeronNestBlock.HATCH) != stage) {
            state = state.with(HeronNestBlock.HATCH, stage);
            world.setBlockState(pos, state, Block.NOTIFY_LISTENERS);
            world.playSound(null, pos, SoundEvents.ENTITY_TURTLE_EGG_CRACK, SoundCategory.NEUTRAL, .25F, 1.3F);
        }
        nest.markDirty();
        if (nest.incubationTicks < needed) return;
        int room = Math.max(
                0,
                HeronPopulation.MAX_PER_CHUNK
                        - HeronPopulation.inChunk(server, pos).size());
        int eggs = state.get(HeronNestBlock.EGGS);
        int hatched = 0;
        for (int i = 0; i < Math.min(eggs, room); i++) {
            if (!HeronPopulation.canAdd(server, pos)) break;
            HeronEntity chick = ModEntities.HERON.create(server);
            if (chick == null) continue;
            chick.initializeChick(pos);
            chick.refreshPositionAndAngles(
                    pos.getX() + .25 + i * .5,
                    pos.getY() + 3.0 / 16.0,
                    pos.getZ() + .5,
                    server.random.nextFloat() * 360,
                    0);
            if (!server.isSpaceEmpty(chick, chick.getBoundingBox()) || !server.spawnEntity(chick)) continue;
            hatched++;
        }
        if (hatched > 0) {
            int remaining = eggs - hatched;
            server.setBlockState(
                    pos,
                    state.with(HeronNestBlock.EGGS, remaining).with(HeronNestBlock.HATCH, remaining == 0 ? 0 : 2),
                    Block.NOTIFY_ALL);
            if (remaining == 0) nest.incubationTicks = 0;
            nest.markDirty();
            server.playSound(null, pos, SoundEvents.ENTITY_TURTLE_EGG_HATCH, SoundCategory.NEUTRAL, .4F, 1.4F);
            server.spawnParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    pos.getX() + .5,
                    pos.getY() + .8,
                    pos.getZ() + .5,
                    6,
                    .4,
                    .3,
                    .4,
                    .01);
        }
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putInt("IncubationTicks", incubationTicks);
        if (firstParent != null) nbt.putUuid("FirstParent", firstParent);
        if (secondParent != null) nbt.putUuid("SecondParent", secondParent);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        incubationTicks = Math.clamp(nbt.getInt("IncubationTicks"), 0, Math.max(20, Nesting.hatchTicks()));
        firstParent = nbt.containsUuid("FirstParent") ? nbt.getUuid("FirstParent") : null;
        secondParent = nbt.containsUuid("SecondParent") ? nbt.getUuid("SecondParent") : null;
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        nbt.remove("IncubationTicks");
        nbt.remove("FirstParent");
        nbt.remove("SecondParent");
    }
}
