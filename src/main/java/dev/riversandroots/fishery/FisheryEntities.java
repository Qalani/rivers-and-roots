package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;

/** Real, persistent members of a fishery; they never participate in natural spawning. */
public final class FisheryEntities {
    public static final EntityType<FisherySkiffEntity> SKIFF = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("fishery_skiff"),
            FabricEntityTypeBuilder.<FisherySkiffEntity>createMob()
                    .spawnGroup(SpawnGroup.MISC)
                    .entityFactory(FisherySkiffEntity::new)
                    .dimensions(EntityDimensions.fixed(.70F, .56F).withEyeHeight(.45F))
                    .trackRangeBlocks(256)
                    .trackedUpdateRate(2)
                    .defaultAttributes(FisherySkiffEntity::createAttributes)
                    .build());
    public static final EntityType<FisherySkiffEntity> TRANSPORT_SKIFF = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("transport_skiff"),
            FabricEntityTypeBuilder.<FisherySkiffEntity>createMob()
                    .spawnGroup(SpawnGroup.MISC)
                    .entityFactory(FisherySkiffEntity::new)
                    .dimensions(EntityDimensions.fixed(.90F, .66F).withEyeHeight(.45F))
                    .trackRangeBlocks(256)
                    .trackedUpdateRate(2)
                    .defaultAttributes(FisherySkiffEntity::createAttributes)
                    .build());
    /** A Transport Skiff's overland sibling: the same crewed hull class, its own size, model and footprint. */
    public static final EntityType<FisherySkiffEntity> CARGO_WAGON = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("cargo_wagon"),
            FabricEntityTypeBuilder.<FisherySkiffEntity>createMob()
                    .spawnGroup(SpawnGroup.MISC)
                    .entityFactory(FisherySkiffEntity::new)
                    .dimensions(EntityDimensions.fixed(.90F, .72F).withEyeHeight(.45F))
                    .trackRangeBlocks(256)
                    .trackedUpdateRate(2)
                    .defaultAttributes(FisherySkiffEntity::createAttributes)
                    .build());

    public static final EntityType<FisheryDockhandEntity> DOCKHAND = Registry.register(
            Registries.ENTITY_TYPE,
            RiversAndRoots.id("fishery_dockhand"),
            FabricEntityTypeBuilder.<FisheryDockhandEntity>createMob()
                    .spawnGroup(SpawnGroup.MISC)
                    .entityFactory(FisheryDockhandEntity::new)
                    .dimensions(EntityDimensions.fixed(.30F, .58F).withEyeHeight(.50F))
                    .trackRangeBlocks(128)
                    .trackedUpdateRate(2)
                    .defaultAttributes(FisheryDockhandEntity::createAttributes)
                    .build());

    private FisheryEntities() {}

    public static void register() {
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if ((entity instanceof FisherySkiffEntity || entity instanceof FisheryDockhandEntity)
                    && entity.getRemovalReason() != null
                    && entity.getRemovalReason().shouldDestroy())
                FisheryCrewState.get(world).destroyed(entity.getUuid(), world.getTime());
        });
    }
}
