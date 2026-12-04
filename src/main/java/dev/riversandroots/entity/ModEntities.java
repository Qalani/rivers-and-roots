package dev.riversandroots.entity;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedState;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnLocationTypes;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Item;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.biome.BiomeKeys;

public final class ModEntities {
    public static final EntityType<HeronEntity> HERON = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("heron"),
            FabricEntityTypeBuilder.<HeronEntity>createMob()
                    .spawnGroup(SpawnGroup.CREATURE)
                    .entityFactory(HeronEntity::new)
                    .dimensions(EntityDimensions.changing(0.65F, 1.6F).withEyeHeight(1.49F))
                    .trackRangeBlocks(64)
                    .trackedUpdateRate(3)
                    .defaultAttributes(HeronEntity::createAttributes)
                    .spawnRestriction(
                            SpawnLocationTypes.UNRESTRICTED, Heightmap.Type.OCEAN_FLOOR, ModEntities::canSpawn)
                    .build());

    public static final Item HERON_SPAWN_EGG = Registry.register(
            Registries.ITEM,
            RiversAndRoots.id("heron_spawn_egg"),
            new HeronSpawnEggItem(HERON, 0x87969C, 0xE1B459, new Item.Settings()));

    public static final EntityType<WhiteTailedEagleEntity> WHITE_TAILED_EAGLE = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("white_tailed_eagle"),
            FabricEntityTypeBuilder.<WhiteTailedEagleEntity>createMob()
                    .spawnGroup(SpawnGroup.CREATURE)
                    .entityFactory(WhiteTailedEagleEntity::new)
                    .dimensions(EntityDimensions.changing(0.8F, 0.95F).withEyeHeight(0.85F))
                    .trackRangeBlocks(96)
                    .trackedUpdateRate(2)
                    .defaultAttributes(WhiteTailedEagleEntity::createAttributes)
                    .build());

    public static final Item WHITE_TAILED_EAGLE_SPAWN_EGG = Registry.register(
            Registries.ITEM,
            RiversAndRoots.id("white_tailed_eagle_spawn_egg"),
            new SpawnEggItem(WHITE_TAILED_EAGLE, 0x5B4330, 0xF2EEE3, new Item.Settings()));

    private ModEntities() {}

    public static void register() {
        ((HeronSpawnEggItem) HERON_SPAWN_EGG).registerDispenser();
        BiomeModifications.addSpawn(
                BiomeSelectors.includeByKey(BiomeKeys.RIVER, BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP),
                SpawnGroup.CREATURE,
                HERON,
                6,
                1,
                2);
    }

    private static boolean canSpawn(
            EntityType<HeronEntity> type, ServerWorldAccess world, SpawnReason reason, BlockPos pos, Random random) {
        if (reason == SpawnReason.COMMAND) return true;
        if (world instanceof ServerWorld server && !HeronPopulation.canAdd(server, pos)) return false;
        if (reason == SpawnReason.SPAWN_EGG) return true;
        if (!WetlandSpawnRules.readable(world, pos)) return false;
        for (Direction side : Direction.Type.HORIZONTAL)
            if (!WetlandSpawnRules.readable(world, pos.offset(side))) return false;
        if (!HeronHabitat.isWadingCell(world, pos) && !HeronHabitat.isShallowWater(world, pos.down())) return false;
        if (world.getLightLevel(pos) < 8) return false;
        // World generation runs on workers with protochunk terrain. Do not query
        // the live world's chunk futures or its server-thread watershed cache.
        if (reason == SpawnReason.CHUNK_GENERATION || !(world instanceof ServerWorld)) return random.nextInt(3) == 0;
        WatershedState state = WatershedManager.getState((ServerWorld) world, pos);
        return state == WatershedState.THRIVING || (state == WatershedState.NORMAL && random.nextInt(3) == 0);
    }
}
