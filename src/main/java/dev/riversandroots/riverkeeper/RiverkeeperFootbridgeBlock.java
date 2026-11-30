package dev.riversandroots.riverkeeper;

import com.mojang.serialization.MapCodec;
import net.minecraft.state.property.IntProperty;

public final class RiverkeeperFootbridgeBlock extends RiverkeeperStructureBlock {
    public static final MapCodec<RiverkeeperFootbridgeBlock> CODEC = createCodec(RiverkeeperFootbridgeBlock::new);
    public static final IntProperty PART = IntProperty.of("part", 0, 5);

    public RiverkeeperFootbridgeBlock(Settings settings) {
        super(settings);
    }

    @Override
    public MapCodec<RiverkeeperFootbridgeBlock> getCodec() {
        return CODEC;
    }

    @Override
    public IntProperty partProperty() {
        return PART;
    }

    @Override
    public RiverkeeperStructureGeometry.Layout layout() {
        return RiverkeeperStructureGeometry.FOOTBRIDGE;
    }
}
