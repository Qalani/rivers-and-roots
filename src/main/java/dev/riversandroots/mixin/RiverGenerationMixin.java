package dev.riversandroots.mixin;

import dev.riversandroots.ecology.RiverEcology;
import net.minecraft.util.collection.BoundedRegionArray;
import net.minecraft.world.chunk.AbstractChunkHolder;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkGenerationContext;
import net.minecraft.world.chunk.ChunkGenerationStep;
import net.minecraft.world.chunk.ChunkGenerating;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** SPAWN runs only on newly generated chunks; loading an old chunk never invents an original baseline. */
@Mixin(ChunkGenerating.class)
public abstract class RiverGenerationMixin {
    @Inject(method="generateEntities",at=@At("HEAD"))
    private static void riversandroots$rememberOriginalHabitat(ChunkGenerationContext context,ChunkGenerationStep step,
            BoundedRegionArray<AbstractChunkHolder> chunks,Chunk chunk,CallbackInfoReturnable<CompletableFuture<Chunk>> callback){
        RiverEcology.captureGeneratedBaseline(context.world(),chunk);
    }
}
