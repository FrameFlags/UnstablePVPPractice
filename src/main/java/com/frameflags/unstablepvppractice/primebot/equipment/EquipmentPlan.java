package com.frameflags.unstablepvppractice.primebot.equipment;

import net.minecraft.entity.EquipmentSlot;

/**
 * What the equip pass should do this tick.
 *
 * <p>At most one mainhand selection and at most one armor swap are planned per
 * tick. The mainhand slot is a main inventory index ({@code 0..35}, hotbar
 * cells are {@code 0..8}), the armor source is also one; both are {@code -1}
 * when idle.
 *
 * @param mainhandSlot main inventory slot to hold in hand, or {@code -1}
 * @param armorSlot    armor slot to fill, or {@code null}
 * @param armorSource  main inventory index holding the candidate, or {@code -1}
 */
public record EquipmentPlan(int mainhandSlot, EquipmentSlot armorSlot, int armorSource) {

    public static final EquipmentPlan NONE = new EquipmentPlan(-1, null, -1);

    public boolean selectsMainhand() {
        return mainhandSlot >= 0;
    }

    public boolean swapsArmor() {
        return armorSlot != null && armorSource >= 0;
    }
}
