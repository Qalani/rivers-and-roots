package dev.riversandroots.mixin;

import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.util.math.AffineTransformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Direct tracked transforms keep a falling tree out of vanilla's NBT codec hot path. */
@Mixin(DisplayEntity.class)
public interface DisplayEntityAccess {
    @Invoker("setTransformation")
    void riversandroots$setTreeTransformation(AffineTransformation transformation);

    @Invoker("setStartInterpolation")
    void riversandroots$startTreeInterpolation(int ticks);
}
