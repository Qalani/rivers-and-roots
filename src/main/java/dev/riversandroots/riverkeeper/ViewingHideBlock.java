package dev.riversandroots.riverkeeper;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

public final class ViewingHideBlock extends RiverkeeperStructureBlock {
    public static final MapCodec<ViewingHideBlock> CODEC = createCodec(ViewingHideBlock::new);
    public static final IntProperty PART = IntProperty.of("part", 0, 31);

    public ViewingHideBlock(Settings settings) {
        super(settings);
    }

    @Override
    public MapCodec<ViewingHideBlock> getCodec() {
        return CODEC;
    }

    @Override
    public IntProperty partProperty() {
        return PART;
    }

    @Override
    public RiverkeeperStructureGeometry.Layout layout() {
        return RiverkeeperStructureGeometry.VIEWING_HIDE;
    }

    @Override
    protected boolean hasClearInterior(World world, BlockPos core, Direction facing) {
        for (int height = 1; height <= 2; height++)
            for (BlockPos pos :
                    new BlockPos[] {core.up(height), core.offset(facing).up(height)}) {
                if (!loaded(world, pos)
                        || !world.isInBuildLimit(pos)
                        || !world.getWorldBorder().contains(pos)) return false;
                var state = world.getBlockState(pos);
                if (!state.isAir()
                        && !(state.isOf(Blocks.WATER) && state.getFluidState().isStill())) return false;
            }
        return true;
    }

    /** Quiet observation only. Damage and nest defence deliberately never consult this helper. */
    public static boolean isQuietlyWatchingFromHide(PlayerEntity player) {
        if (!player.isSneaking() || player.isSpectator()) return false;
        var world = player.getWorld();
        BlockPos floor = BlockPos.ofFloored(player.getX(), player.getY() - .05, player.getZ());
        if (!loaded(world, floor)) return false;
        var state = world.getBlockState(floor);
        if (!(state.getBlock() instanceof ViewingHideBlock hide)
                || hide.layout().offset(state.get(PART), state.get(FACING)).getY() != 0) return false;
        BlockPos core = hide.corePos(state, floor);
        if (!loaded(world, core)
                || !loaded(world, core.up(3))
                || !hide.matches(world.getBlockState(core), 0, state.get(FACING))) return false;
        var roof = world.getBlockState(core.up(3));
        if (!roof.isOf(hide) || !hide.corePos(roof, core.up(3)).equals(core)) return false;
        var body = player.getBoundingBox();
        return body.minX >= core.getX() - .875
                && body.maxX <= core.getX() + 1.875
                && body.minZ >= core.getZ() - .875
                && body.maxZ <= core.getZ() + 1.875
                && player.getY() >= core.getY() + .95
                && player.getY() < core.getY() + 1.15;
    }
}
