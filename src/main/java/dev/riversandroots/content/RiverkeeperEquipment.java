package dev.riversandroots.content;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;

/** Shared by the heron, beaver, reed collision and ordinary fluid movement. */
public final class RiverkeeperEquipment {
    private RiverkeeperEquipment() {}

    public static boolean reedProtection(LivingEntity entity) {
        return entity.getEquippedStack(EquipmentSlot.LEGS).isOf(RestorationContent.TROUSERS);
    }

    public static boolean bracesCurrent(LivingEntity entity) {
        return entity.isSneaking()
                && entity.getEquippedStack(EquipmentSlot.CHEST).isOf(RestorationContent.COAT);
    }

    public static boolean completeSet(LivingEntity entity) {
        return entity.getEquippedStack(EquipmentSlot.HEAD).isOf(RestorationContent.HOOD)
                && entity.getEquippedStack(EquipmentSlot.CHEST).isOf(RestorationContent.COAT)
                && entity.getEquippedStack(EquipmentSlot.LEGS).isOf(RestorationContent.TROUSERS)
                && entity.getEquippedStack(EquipmentSlot.FEET).isOf(RestorationContent.WADERS);
    }

    public static boolean quietApproach(LivingEntity entity) {
        int last = entity.getLastAttackTime();
        boolean recent = (last > 0 || entity.getAttacking() != null) && entity.age - last <= 100;
        return entity.isSneaking() && completeSet(entity) && !recent;
    }
}
