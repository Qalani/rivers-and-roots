package dev.riversandroots.client.model;

import java.io.IOException;
import java.io.Reader;
import java.util.LinkedHashMap;
import java.util.Map;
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

/** Full-size timber meshes; vanilla wrappers supply each block/item's display metadata. */
public final class BeaverDamModels {
    static final Identifier DAM = Identifier.of("riversandroots", "beaver_dam");
    static final Identifier DEFAULT_MODEL = Identifier.of("riversandroots", "block/beaver_dam");
    static final Identifier ITEM_MODEL = Identifier.of("riversandroots", "item/beaver_dam");
    static final Map<Identifier, Identifier> MESH_RESOURCES = meshResources();

    private BeaverDamModels() {}

    private static Map<Identifier, Identifier> meshResources() {
        Map<Identifier, Identifier> resources = new LinkedHashMap<>();
        for (boolean waterlogged : new boolean[] {false, true}) {
            for (int variant = 0; variant < 4; variant++) {
                String name =
                        "beaver_dam" + (waterlogged ? "_waterlogged" : "") + (variant == 0 ? "" : "_alt" + variant);
                resources.put(
                        Identifier.of("riversandroots", "block/" + name),
                        Identifier.of("riversandroots", "models/block/" + name + "_mesh.json"));
            }
        }
        return Map.copyOf(resources);
    }

    public static void register() {
        PreparableModelLoadingPlugin.register(BeaverDamModels::prepare, BeaverDamModels::initialize);
    }

    static CompletableFuture<Map<Identifier, BeaverLodgeMesh>> prepare(ResourceManager resources, Executor executor) {
        return CompletableFuture.supplyAsync(
                () -> {
                    Map<Identifier, BeaverLodgeMesh> meshes = new LinkedHashMap<>();
                    for (var entry : MESH_RESOURCES.entrySet()) {
                        try (Reader reader =
                                resources.getResourceOrThrow(entry.getValue()).getReader()) {
                            meshes.put(entry.getKey(), BeaverLodgeMesh.read(reader));
                        } catch (IOException | RuntimeException failure) {
                            throw new CompletionException(
                                    "Cannot load Rivers and Roots dam geometry from " + entry.getValue() + ": "
                                            + failure.getMessage(),
                                    failure);
                        }
                    }
                    return Map.copyOf(meshes);
                },
                executor);
    }

    static void initialize(Map<Identifier, BeaverLodgeMesh> meshes, ModelLoadingPlugin.Context context) {
        context.modifyModelAfterBake()
                .register(ModelModifier.OVERRIDE_PHASE, (model, bake) -> replace(meshes, model, bake));
    }

    static @Nullable BakedModel replace(
            Map<Identifier, BeaverLodgeMesh> meshes, @Nullable BakedModel model, ModelModifier.AfterBake.Context bake) {
        Identifier resource = bake.resourceId();
        BeaverLodgeMesh mesh =
                resource == null ? null : meshes.get(ITEM_MODEL.equals(resource) ? DEFAULT_MODEL : resource);
        var top = bake.topLevelId();
        if (mesh == null && top != null && top.id().equals(DAM) && top.variant().equals("inventory")) {
            mesh = meshes.get(DEFAULT_MODEL);
        }
        if (mesh == null || model instanceof BeaverLodgeBakedModel) {
            return model;
        }
        if (model == null) {
            throw new IllegalStateException(
                    "Rivers and Roots dam has no baked metadata model for " + (resource != null ? resource : top));
        }
        // The immutable reader/baker already handles arbitrary rotations and precise normals.
        // Sharing it keeps timber rendering and resource reloads consistent with the lodge.
        return new BeaverLodgeBakedModel(mesh, model, bake.settings(), bake.textureGetter());
    }
}
