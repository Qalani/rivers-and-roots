package dev.riversandroots.restoration.woodland;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.riversandroots.RiversAndRoots;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.Biome;

/**
 * The woodland forms: built-in defaults, replaced form by form by valid files at
 * {@code data/<namespace>/habitat_forms/woodland/<id>.json}. An invalid file is logged and its built-in form kept.
 * Forms are server-side only.
 */
public final class WoodlandForms {
    public static final String BROADLEAF = "broadleaf", CONIFER = "conifer", WET = "wet", WOOD_PASTURE = "wood_pasture";
    private static final String DIRECTORY = "habitat_forms/woodland";

    public static final Map<String, WoodlandForm> DEFAULTS = defaults();

    private static volatile Map<String, WoodlandForm> forms = DEFAULTS;
    private static final Map<RegistryKey<Biome>, Optional<WoodlandForm>> BIOMES = new ConcurrentHashMap<>();

    private WoodlandForms() {}

    private static Map<String, WoodlandForm> defaults() {
        Map<String, WoodlandForm> forms = new LinkedHashMap<>();
        forms.put(
                BROADLEAF,
                new WoodlandForm(
                        BROADLEAF,
                        "Broadleaf woodland",
                        List.of(
                                "minecraft:forest",
                                "minecraft:flower_forest",
                                "minecraft:birch_forest",
                                "minecraft:old_growth_birch_forest",
                                "minecraft:dark_forest",
                                "minecraft:jungle",
                                "minecraft:sparse_jungle",
                                "minecraft:bamboo_jungle",
                                "#minecraft:is_forest",
                                "#minecraft:is_jungle"),
                        0,
                        4,
                        new WoodlandForm.Targets(.65, .85, .05, .15, .40, .20, 3, .08, .05, .60)));
        forms.put(
                CONIFER,
                new WoodlandForm(
                        CONIFER,
                        "Conifer woodland",
                        List.of(
                                "minecraft:taiga",
                                "minecraft:snowy_taiga",
                                "minecraft:old_growth_pine_taiga",
                                "minecraft:old_growth_spruce_taiga",
                                "minecraft:windswept_forest",
                                "minecraft:grove",
                                "#minecraft:is_taiga"),
                        0,
                        4,
                        new WoodlandForm.Targets(.55, .80, .04, .10, .35, .40, 2, .10, .06, .50)));
        forms.put(
                WET,
                new WoodlandForm(
                        WET,
                        "Wet woodland",
                        List.of("minecraft:swamp", "minecraft:mangrove_swamp"),
                        0,
                        4,
                        new WoodlandForm.Targets(.45, .75, .06, .15, .50, .35, 2, .15, .04, .60)));
        forms.put(
                WOOD_PASTURE,
                new WoodlandForm(
                        WOOD_PASTURE,
                        "Open wood pasture",
                        List.of(
                                "minecraft:cherry_grove",
                                "minecraft:savanna",
                                "minecraft:savanna_plateau",
                                "minecraft:windswept_savanna",
                                "#minecraft:is_savanna"),
                        0,
                        12,
                        new WoodlandForm.Targets(.15, .40, .10, .05, .70, .05, 2, .10, .15, .40)));
        return Map.copyOf(forms);
    }

    public static void initialize() {
        ResourceManagerHelper.get(ResourceType.SERVER_DATA)
                .registerReloadListener(new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public Identifier getFabricId() {
                        return RiversAndRoots.id("woodland_forms");
                    }

                    @Override
                    public void reload(ResourceManager manager) {
                        load(manager);
                    }
                });
    }

    static void load(ResourceManager manager) {
        Map<String, WoodlandForm> loaded = new LinkedHashMap<>(DEFAULTS);
        var found = manager.findResources(DIRECTORY, id -> id.getPath().endsWith(".json"));
        for (var entry : found.entrySet()) {
            String path = entry.getKey().getPath();
            String id = path.substring(DIRECTORY.length() + 1, path.length() - ".json".length());
            if (!id.matches("[a-z0-9_]{1,32}")) {
                RiversAndRoots.LOGGER.warn("Ignoring woodland form {}: invalid form ID", entry.getKey());
                continue;
            }
            try (var reader = new InputStreamReader(entry.getValue().getInputStream(), StandardCharsets.UTF_8)) {
                parse(id, reader).ifPresent(form -> loaded.put(id, form));
            } catch (Exception e) {
                RiversAndRoots.LOGGER.warn("Keeping the built-in woodland form {}: {}", id, e.getMessage());
            }
        }
        forms = Map.copyOf(loaded);
        BIOMES.clear();
    }

    /** Reads one form file; an invalid file is logged and gives nothing. */
    static Optional<WoodlandForm> parse(String id, Reader reader) {
        try {
            var result = WoodlandForm.Data.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader));
            if (result.result().isPresent())
                return Optional.of(result.result().get().form(id));
            RiversAndRoots.LOGGER.warn(
                    "Keeping the built-in woodland form {}: {}",
                    id,
                    result.error().map(e -> e.message()).orElse("invalid"));
        } catch (RuntimeException e) {
            RiversAndRoots.LOGGER.warn("Keeping the built-in woodland form {}: {}", id, e.getMessage());
        }
        return Optional.empty();
    }

    /** Restores the built-in forms, for tests. */
    static void reset() {
        forms = DEFAULTS;
        BIOMES.clear();
    }

    public static WoodlandForm get(String id) {
        var form = forms.get(id);
        return form != null ? form : fallback();
    }

    public static WoodlandForm fallback() {
        var form = forms.get(BROADLEAF);
        return form != null ? form : DEFAULTS.get(BROADLEAF);
    }

    /**
     * The form a biome maps to, or empty when the biome is not woodland. An exact biome ID beats a tag; among equal
     * matches, the higher priority and then the lower form ID wins.
     */
    public static Optional<WoodlandForm> classify(RegistryEntry<Biome> biome) {
        var key = biome.getKey().orElse(null);
        if (key == null) return match(biome);
        return BIOMES.computeIfAbsent(key, ignored -> match(biome));
    }

    private static Optional<WoodlandForm> match(RegistryEntry<Biome> biome) {
        WoodlandForm best = null;
        int bestScore = Integer.MIN_VALUE;
        for (var form : forms.values()) {
            int specificity = 0;
            for (String entry : form.biomes()) {
                if (entry.startsWith("#")) {
                    var tag = Identifier.tryParse(entry.substring(1));
                    if (tag != null && biome.isIn(TagKey.of(RegistryKeys.BIOME, tag)))
                        specificity = Math.max(specificity, 1);
                } else {
                    var id = Identifier.tryParse(entry);
                    if (id != null && biome.matchesId(id)) specificity = 2;
                }
            }
            if (specificity == 0) continue;
            int score = specificity * 1_000_000 + form.priority();
            if (best == null
                    || score > bestScore
                    || score == bestScore && form.id().compareTo(best.id()) < 0) {
                best = form;
                bestScore = score;
            }
        }
        return Optional.ofNullable(best);
    }

    public static Map<String, WoodlandForm> all() {
        return forms;
    }
}
