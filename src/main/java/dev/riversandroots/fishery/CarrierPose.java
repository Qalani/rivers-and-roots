package dev.riversandroots.fishery;

import java.util.UUID;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Rarity;
import org.jetbrains.annotations.Nullable;

/**
 * How a Carrier's Hut Cogling carries what it holds, chosen from the stack and the Cogling's personality. The
 * choice is a pure function of the item, its count, the personality and the Cogling's id, so every client draws
 * the same Cogling the same way on every trip with the same load.
 */
public enum CarrierPose {
    /** Hugged to the chest in a crate: the everyday way. */
    CHEST_CRATE,
    /** A sack of small things slung over one shoulder. */
    SHOULDER_SACK,
    /** Logs, planks and poles tucked under one arm. */
    UNDER_ARM,
    /** A single block balanced on the head with both hands steadying it. */
    ON_HEAD,
    /** Food and crops in a basket on the back. */
    BACK_BASKET,
    /** A big load of produce split between two baskets on a shoulder yoke. */
    YOKE,
    /** A fish held up proudly by the tail. */
    BY_THE_TAIL,
    /** A tool or weapon over the shoulder, like a woodcutter's axe. */
    TOOL_ON_SHOULDER,
    /** A wobbling tower of crates, peeked around. */
    TOWER,
    /** Something fragile cradled like a baby. */
    CRADLED,
    /** A heavy sack dragged along behind: a grumbler's way. */
    DRAGGED,
    /** Something rare or enchanted held high overhead: a show-off's way. */
    OVERHEAD;

    /** True while this way of carrying needs the left hand; a free hand can still wave, shake or high-five. */
    public boolean leftBusy() {
        return switch (this) {
            case CHEST_CRATE, UNDER_ARM, ON_HEAD, YOKE, TOWER, CRADLED, OVERHEAD -> true;
            default -> false;
        };
    }

    /** True while this way of carrying needs the right hand. */
    public boolean rightBusy() {
        return switch (this) {
            case BACK_BASKET, UNDER_ARM -> false;
            default -> true;
        };
    }

    /** A hand free for a handshake or a high five: the right if it can, else the left. */
    public boolean handFree() {
        return !leftBusy() || !rightBusy();
    }

    /** The pose for this load, or null with nothing in hand. */
    @Nullable
    public static CarrierPose of(ItemStack stack, FisheryCrewPersonality personality, UUID id) {
        if (stack.isEmpty()) return null;
        boolean showOff = personality == FisheryCrewPersonality.SHOW_OFF;
        Rarity rarity = stack.getRarity();
        if (rarity == Rarity.RARE || rarity == Rarity.EPIC || stack.hasGlint() || showOff && rarity != Rarity.COMMON)
            return OVERHEAD;
        if (stack.isIn(ItemTags.FISHES)) return BY_THE_TAIL;
        if (fragile(stack)) return CRADLED;
        if (stack.getMaxCount() == 1 || stack.isDamageable()) return TOOL_ON_SHOULDER;
        int count = stack.getCount();
        if (heavy(stack))
            return personality == FisheryCrewPersonality.GRUMBLER && count >= 4
                    ? DRAGGED
                    : count >= 8 ? TOWER : ON_HEAD;
        if (wooden(stack)) return UNDER_ARM;
        if (stack.contains(DataComponentTypes.FOOD)
                || stack.isIn(ItemTags.VILLAGER_PLANTABLE_SEEDS)
                || stack.isOf(Items.WHEAT)
                || stack.isOf(Items.SUGAR_CANE)) return count >= 12 ? YOKE : BACK_BASKET;
        if (stack.getItem() instanceof BlockItem) {
            if (count >= (showOff ? 6 : 12)) return TOWER;
            // Storytellers like to balance a block on their heads while they chatter; others just hug it.
            return personality == FisheryCrewPersonality.STORYTELLER || (id.getLeastSignificantBits() & 3) == 0
                    ? ON_HEAD
                    : CHEST_CRATE;
        }
        if (personality == FisheryCrewPersonality.GRUMBLER && count >= 12) return DRAGGED;
        return count >= 8 ? SHOULDER_SACK : CHEST_CRATE;
    }

    private static String path(ItemStack stack) {
        return Registries.ITEM.getId(stack.getItem()).getPath();
    }

    static boolean fragile(ItemStack stack) {
        if (stack.isOf(Items.EGG)
                || stack.isOf(Items.TURTLE_EGG)
                || stack.isOf(Items.SNIFFER_EGG)
                || stack.isOf(Items.FLOWER_POT)
                || stack.isOf(Items.DECORATED_POT)
                || stack.isOf(Items.CAKE)
                || stack.isOf(Items.GLASS_BOTTLE)
                || stack.isOf(Items.POTION)
                || stack.isOf(Items.HONEY_BOTTLE)) return true;
        return path(stack).contains("glass");
    }

    static boolean heavy(ItemStack stack) {
        String path = path(stack);
        return path.endsWith("_ore")
                || path.startsWith("raw_")
                || path.equals("anvil")
                || path.equals("iron_block")
                || path.equals("gold_block")
                || path.equals("copper_block")
                || path.equals("cobblestone")
                || path.equals("stone")
                || path.equals("deepslate")
                || path.equals("cobbled_deepslate");
    }

    static boolean wooden(ItemStack stack) {
        return stack.isIn(ItemTags.LOGS)
                || stack.isIn(ItemTags.PLANKS)
                || stack.isOf(Items.STICK)
                || stack.isOf(Items.BAMBOO)
                || stack.isIn(ItemTags.WOODEN_SLABS);
    }
}
