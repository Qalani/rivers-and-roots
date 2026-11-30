package dev.riversandroots.vole;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.MapColor;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnLocationTypes;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.biome.BiomeKeys;

/** Small bank wildlife, a passive shelter, and bounded arrivals in existing restored reaches. */
public final class WaterVoleContent {
    public static final EntityType<WaterVoleEntity> WATER_VOLE = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("water_vole"),
            FabricEntityTypeBuilder.<WaterVoleEntity>createMob()
                    .spawnGroup(SpawnGroup.CREATURE)
                    .entityFactory(WaterVoleEntity::new)
                    .dimensions(EntityDimensions.changing(.4F, .35F).withEyeHeight(.26F))
                    .trackRangeBlocks(48)
                    .trackedUpdateRate(3)
                    .defaultAttributes(WaterVoleEntity::createAttributes)
                    .spawnRestriction(
                            SpawnLocationTypes.UNRESTRICTED,
                            Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                            WaterVoleContent::canSpawn)
                    .build());
    public static final Item WATER_VOLE_SPAWN_EGG =
            new SpawnEggItem(WATER_VOLE, 0x674A35, 0xC6A87A, new Item.Settings());
    public static final WaterVoleBurrowBlock BURROW = new WaterVoleBurrowBlock(AbstractBlock.Settings.create()
            .mapColor(MapColor.DIRT_BROWN)
            .strength(.6F)
            .sounds(BlockSoundGroup.ROOTED_DIRT)
            .nonOpaque());
    public static final BlockItem BURROW_ITEM = new BlockItem(BURROW, new Item.Settings());

    private WaterVoleContent() {}

    public static void register() {
        Registry.register(Registries.ITEM, RiversAndRoots.id("water_vole_spawn_egg"), WATER_VOLE_SPAWN_EGG);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("water_vole_burrow"), BURROW);
        Registry.register(Registries.ITEM, RiversAndRoots.id("water_vole_burrow"), BURROW_ITEM);
        BiomeModifications.addSpawn(
                BiomeSelectors.includeByKey(BiomeKeys.RIVER, BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP),
                SpawnGroup.CREATURE,
                WATER_VOLE,
                4,
                1,
                2);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.SPAWN_EGGS).register(e -> e.add(WATER_VOLE_SPAWN_EGG));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.NATURAL).register(e -> e.add(BURROW_ITEM));
    }

    public static boolean enabled() {
        return RiversAndRoots.CONFIG == null || RiversAndRoots.CONFIG.waterVolesEnabled;
    }

    public static boolean canSpawn(
            EntityType<WaterVoleEntity> type,
            ServerWorldAccess world,
            SpawnReason reason,
            BlockPos pos,
            Random random) {
        if (reason == SpawnReason.COMMAND || reason == SpawnReason.SPAWN_EGG) return true;
        if (!enabled()
                || RiversAndRoots.CONFIG != null && RiversAndRoots.CONFIG.waterVoleLocalPopulationCap == 0
                || !WaterVoleHabitat.readable(world, pos)
                || world.getLightLevel(pos) < 8
                || world.getBiome(pos).isIn(BiomeTags.IS_OCEAN)) return false;
        // Generation regions are consulted directly. Never enter live server caches or entity indices from a worker.
        return world instanceof ServerWorld server && reason != SpawnReason.CHUNK_GENERATION
                ? WaterVoleHabitat.canSupportPopulation(server, pos)
                : WaterVoleHabitat.connectedCover(world, pos, WaterVoleHabitat.REQUIRED_CONNECTED_COVER)
                        >= WaterVoleHabitat.REQUIRED_CONNECTED_COVER;
    }
    /** Called by the existing staggered wildlife pulse, at most one new animal per assessed reach. */
    public static boolean replenish(ServerWorld world, BlockPos water) {
        if (!enabled()
                || !world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)
                || !WaterVoleHabitat.readable(world, water)
                || world.getBiome(water).isIn(BiomeTags.IS_OCEAN)) return false;
        BlockPos bank = WaterVoleHabitat.findCoveredBank(world, water, 8, world.random);
        if (bank == null || !WaterVoleHabitat.canSupportPopulation(world, bank)) return false;
        var animal = WATER_VOLE.create(world);
        if (animal == null) return false;
        animal.refreshPositionAndAngles(
                bank.getX() + .5, bank.getY() + .02, bank.getZ() + .5, world.random.nextFloat() * 360, 0);
        if (!animal.canSpawn(world)) return false;
        animal.setPersistent();
        return world.spawnEntity(animal);
    }
}
