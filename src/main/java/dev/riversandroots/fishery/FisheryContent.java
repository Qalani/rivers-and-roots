package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;

public final class FisheryContent {
    public static final List<SustainableFisheryBlock> FISHERIES =
            List.of(station(1), station(2), station(3), station(4));
    public static BlockEntityType<SustainableFisheryBlockEntity> BLOCK_ENTITY;
    public static final FisheryUpgradeBlock LANDING = module(FisheryUpgradeBlock.Kind.LANDING);
    public static final FisheryUpgradeBlock DOCK = module(FisheryUpgradeBlock.Kind.DOCK);
    public static final FisheryUpgradeBlock SCANNER = module(FisheryUpgradeBlock.Kind.SCANNER);
    public static final FisheryUpgradeBlock CATCH_STORE = module(FisheryUpgradeBlock.Kind.STORAGE);
    public static BlockEntityType<FisheryCatchStoreBlockEntity> CATCH_STORE_ENTITY;
    public static final RiverSkiffItem SKIFF_ITEM = new RiverSkiffItem(new Item.Settings().maxCount(1));
    public static final RiverSkiffItem TRANSPORT_SKIFF_ITEM = new RiverSkiffItem(new Item.Settings().maxCount(1), true);
    public static final CargoWagonItem CARGO_WAGON_ITEM = new CargoWagonItem(new Item.Settings().maxCount(1));
    public static final RiverCrewItem CREW_ITEM = new RiverCrewItem(new Item.Settings().maxCount(16));

    private FisheryContent() {}

    private static FisheryUpgradeBlock module(FisheryUpgradeBlock.Kind kind) {
        return new FisheryUpgradeBlock(
                kind,
                AbstractBlock.Settings.create()
                        .mapColor(MapColor.SPRUCE_BROWN)
                        .strength(2.5F, 6.0F)
                        .sounds(BlockSoundGroup.WOOD)
                        .nonOpaque());
    }

    private static SustainableFisheryBlock station(int tier) {
        return new SustainableFisheryBlock(
                tier,
                AbstractBlock.Settings.create()
                        .mapColor(MapColor.SPRUCE_BROWN)
                        .strength(2.5F, 6.0F)
                        .sounds(BlockSoundGroup.WOOD)
                        .nonOpaque());
    }

    public static String id(int tier) {
        return tier == 1 ? "sustainable_fishery" : "sustainable_fishery_" + tier;
    }

    public static void register() {
        Registry.register(Registries.ITEM, RiversAndRoots.id("fishery_skiff"), SKIFF_ITEM);
        Registry.register(Registries.ITEM, RiversAndRoots.id("transport_skiff"), TRANSPORT_SKIFF_ITEM);
        Registry.register(Registries.ITEM, RiversAndRoots.id("cargo_wagon"), CARGO_WAGON_ITEM);
        Registry.register(Registries.ITEM, RiversAndRoots.id("river_crew"), CREW_ITEM);
        for (var block : FISHERIES) {
            Registry.register(Registries.BLOCK, RiversAndRoots.id(id(block.tier())), block);
            Registry.register(
                    Registries.ITEM, RiversAndRoots.id(id(block.tier())), new BlockItem(block, new Item.Settings()));
        }
        BLOCK_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("sustainable_fishery"),
                FabricBlockEntityTypeBuilder.create(SustainableFisheryBlockEntity::new, FISHERIES.toArray(Block[]::new))
                        .build());
        String[] names = {"fishery_landing", "fishery_dock", "fishery_scanner", "fishery_catch_store"};
        FisheryUpgradeBlock[] modules = {LANDING, DOCK, SCANNER, CATCH_STORE};
        for (int i = 0; i < modules.length; i++) {
            Registry.register(Registries.BLOCK, RiversAndRoots.id(names[i]), modules[i]);
            Registry.register(
                    Registries.ITEM, RiversAndRoots.id(names[i]), new BlockItem(modules[i], new Item.Settings()));
        }
        CATCH_STORE_ENTITY = Registry.register(
                Registries.BLOCK_ENTITY_TYPE,
                RiversAndRoots.id("fishery_catch_store"),
                FabricBlockEntityTypeBuilder.create(FisheryCatchStoreBlockEntity::new, CATCH_STORE)
                        .build());
        FisheryEntities.register();
        FisheryManager.register();
    }
}
