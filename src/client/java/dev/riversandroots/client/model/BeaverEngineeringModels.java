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

/** Exact full-size timber meshes for shared stockpiles, reinforced banks and dam-aperture rims. */
public final class BeaverEngineeringModels {
    static final Map<Identifier, Identifier> MESH_RESOURCES = meshResources();
    static final Map<Identifier, Identifier> ITEM_MODELS = Map.of(
            id("beaver_stockpile"), id("block/beaver_stockpile_stocked"),
            id("beaver_reinforced_mud"), id("block/beaver_reinforced_mud"),
            id("beaver_access_ramp"), id("block/beaver_access_ramp"),
            id("beaver_dam_opening"), id("block/beaver_dam_opening_rim15"));

    private BeaverEngineeringModels() {}

    private static Identifier id(String path) {
        return Identifier.of("riversandroots", path);
    }

    private static Map<Identifier, Identifier> meshResources() {
        Map<Identifier, Identifier> resources = new LinkedHashMap<>();
        for (String tier : new String[] {"empty", "low", "stocked", "overflowing"})
            add(resources, "beaver_stockpile_" + tier);
        for (int variant = 0; variant < 4; variant++)
            add(resources, "beaver_reinforced_mud" + (variant == 0 ? "" : "_alt" + variant));
        for (int variant = 0; variant < 4; variant++)
            add(resources, "beaver_reinforced_mud" + (variant == 0 ? "" : "_alt" + variant) + "_capped");
        for (int variant = 0; variant < 4; variant++)
            add(resources, "beaver_dam_border" + (variant == 0 ? "" : "_alt" + variant));
        for (int rim = 1; rim < 16; rim++) add(resources, "beaver_dam_opening_rim" + rim);
        add(resources, "beaver_access_ramp");
        return Map.copyOf(resources);
    }

    private static void add(Map<Identifier, Identifier> resources, String name) {
        resources.put(id("block/" + name), id("models/block/" + name + "_mesh.json"));
    }

    public static void register() {
        PreparableModelLoadingPlugin.register(BeaverEngineeringModels::prepare, BeaverEngineeringModels::initialize);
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
                                    "Cannot load Rivers and Roots engineering geometry from " + entry.getValue() + ": "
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
        Identifier meshId = resource;
        if (resource != null
                && resource.getNamespace().equals("riversandroots")
                && resource.getPath().startsWith("item/")) {
            meshId = ITEM_MODELS.get(id(resource.getPath().substring("item/".length())));
        }
        BeaverLodgeMesh mesh = meshId == null ? null : meshes.get(meshId);
        var top = bake.topLevelId();
        if (mesh == null && top != null && top.variant().equals("inventory")) {
            Identifier itemMesh = ITEM_MODELS.get(top.id());
            if (itemMesh != null) mesh = meshes.get(itemMesh);
        }
        if (mesh == null || model instanceof BeaverLodgeBakedModel) return model;
        if (model == null)
            throw new IllegalStateException("Rivers and Roots engineering block has no baked metadata model for "
                    + (resource != null ? resource : top));
        return new BeaverLodgeBakedModel(mesh, model, bake.settings(), bake.textureGetter());
    }
}
