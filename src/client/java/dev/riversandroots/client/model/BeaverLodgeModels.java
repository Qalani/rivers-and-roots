package dev.riversandroots.client.model;

import java.io.IOException;
import java.io.Reader;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Nullable;

/** Reload-scoped geometry: vanilla JSON parents still supply inventory transforms and metadata. */
public final class BeaverLodgeModels {
    static final Identifier MESH = Identifier.of("riversandroots", "models/block/beaver_lodge_mesh.json");
    static final Identifier LEGACY_MESH = Identifier.of("riversandroots", "models/block/beaver_lodge_legacy_mesh.json");
    static final Identifier LEGACY_MODEL = Identifier.of("riversandroots", "block/beaver_lodge_legacy");
    static final Identifier LODGE = Identifier.of("riversandroots", "beaver_lodge");
    private static final Set<Identifier> RESOURCE_MODELS = Set.of(
            Identifier.of("riversandroots", "block/beaver_lodge"),
            Identifier.of("riversandroots", "block/beaver_lodge_alt1"),
            Identifier.of("riversandroots", "item/beaver_lodge"),
            LEGACY_MODEL);

    private BeaverLodgeModels() {}

    public static void register() {
        PreparableModelLoadingPlugin.register(BeaverLodgeModels::prepare, BeaverLodgeModels::initialize);
    }

    record Prepared(BeaverLodgeMesh current, BeaverLodgeMesh legacy) {}

    static CompletableFuture<Prepared> prepare(ResourceManager resources, Executor executor) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try (Reader reader = resources.getResourceOrThrow(MESH).getReader();
                            Reader legacy =
                                    resources.getResourceOrThrow(LEGACY_MESH).getReader()) {
                        return new Prepared(BeaverLodgeMesh.read(reader), BeaverLodgeMesh.read(legacy));
                    } catch (IOException | RuntimeException failure) {
                        throw new CompletionException(
                                "Cannot load Rivers and Roots lodge geometry from " + MESH + ": "
                                        + failure.getMessage(),
                                failure);
                    }
                },
                executor);
    }

    static void initialize(Prepared mesh, ModelLoadingPlugin.Context context) {
        context.modifyModelAfterBake()
                .register(ModelModifier.OVERRIDE_PHASE, (model, bake) -> replace(mesh, model, bake));
    }

    static @Nullable BakedModel replace(
            Prepared mesh, @Nullable BakedModel model, ModelModifier.AfterBake.Context bake) {
        var id = bake.resourceId();
        boolean resource = id != null && RESOURCE_MODELS.contains(id);
        var top = bake.topLevelId();
        boolean inventory =
                top != null && top.id().equals(LODGE) && top.variant().equals("inventory");
        if (!resource && !inventory || model instanceof BeaverLodgeBakedModel) return model;
        if (model == null)
            throw new IllegalStateException(
                    "Rivers and Roots lodge has no baked metadata model for " + (resource ? bake.resourceId() : top));
        return new BeaverLodgeBakedModel(
                LEGACY_MODEL.equals(id) ? mesh.legacy() : mesh.current(), model, bake.settings(), bake.textureGetter());
    }
}
