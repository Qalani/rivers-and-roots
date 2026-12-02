package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import java.util.Locale;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Two physical sockets, each accepting one of four clearly distinct module tiers. */
public final class TransportSkiffModules {
    public enum Kind {
        SPEED,
        CAPACITY
    }

    /**
     * Storage behind the hold. It stays larger than any unlocked hold, so a hold saved when skiffs carried more keeps
     * those stacks; they unload at the next landing or drop if the hull is broken.
     */
    public static final int MAX_CARGO_SLOTS = 54;
    /** Four slots of sixteen items, and two more slots for each Capacity tier: one to three times the base hold. */
    public static final int BASE_CARGO_SLOTS = 4, SLOTS_PER_TIER = 2, STACK_LIMIT = 16;

    public static final int MAX_UNLOCKED_SLOTS = BASE_CARGO_SLOTS + 4 * SLOTS_PER_TIER;
    private static final int[] PARCELS = {16, 24, 32, 48, 64};
    public static final List<Module> SPEED =
            List.of(module(Kind.SPEED, 1), module(Kind.SPEED, 2), module(Kind.SPEED, 3), module(Kind.SPEED, 4));
    public static final List<Module> CAPACITY = List.of(
            module(Kind.CAPACITY, 1), module(Kind.CAPACITY, 2), module(Kind.CAPACITY, 3), module(Kind.CAPACITY, 4));
    public static ScreenHandlerType<TransportSkiffScreenHandler> SCREEN_HANDLER;

    private TransportSkiffModules() {}

    private static Module module(Kind kind, int tier) {
        return new Module(kind, tier, new Item.Settings().maxCount(1));
    }

    public static void register() {
        for (Module module : SPEED)
            Registry.register(Registries.ITEM, RiversAndRoots.id("transport_speed_upgrade_" + module.tier), module);
        for (Module module : CAPACITY)
            Registry.register(Registries.ITEM, RiversAndRoots.id("transport_capacity_upgrade_" + module.tier), module);
        SCREEN_HANDLER = Registry.register(
                Registries.SCREEN_HANDLER,
                RiversAndRoots.id("transport_skiff"),
                new ScreenHandlerType<>(TransportSkiffScreenHandler::new, FeatureFlags.VANILLA_FEATURES));
    }

    public static int tier(ItemStack stack, Kind kind) {
        return !stack.isEmpty() && stack.getItem() instanceof Module module && module.kind == kind ? module.tier : 0;
    }

    public static int cargoSlots(int tier) {
        return BASE_CARGO_SLOTS + Math.clamp(tier, 0, 4) * SLOTS_PER_TIER;
    }

    public static int parcelLimit(int tier) {
        return PARCELS[Math.clamp(tier, 0, 4)];
    }

    public static float speedMultiplier(int tier) {
        return 1 + Math.clamp(tier, 0, 4) * .2F;
    }

    public static String roman(int tier) {
        return switch (tier) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            default -> "—";
        };
    }

    public static final class Module extends Item {
        private final Kind kind;
        private final int tier;

        private Module(Kind kind, int tier, Settings settings) {
            super(settings);
            this.kind = kind;
            this.tier = tier;
        }

        public Kind kind() {
            return kind;
        }

        public int tier() {
            return tier;
        }

        @Override
        public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
            tooltip.add(Text.translatable(
                            kind == Kind.SPEED
                                    ? "transport.riversandroots.speed_hint"
                                    : "transport.riversandroots.capacity_hint")
                    .formatted(Formatting.GRAY));
            tooltip.add(
                    kind == Kind.SPEED
                            ? Text.translatable(
                                            "transport.riversandroots.speed_effect",
                                            String.format(Locale.ROOT, "%.1f", speedMultiplier(tier)))
                                    .formatted(Formatting.AQUA)
                            : Text.translatable(
                                            "transport.riversandroots.capacity_effect",
                                            cargoSlots(tier),
                                            parcelLimit(tier),
                                            STACK_LIMIT)
                                    .formatted(Formatting.AQUA));
        }
    }
}
