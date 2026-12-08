package com.frameflags.unstablepvppractice.primebot.capability;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.util.Identifier;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable normalized description of one inventory slot's contents.
 *
 * <p>Stores copied primitives and identifiers only. Never retains the source
 * {@code ItemStack}, component instances, or inventory references, so later
 * mutation of the game inventory cannot alter published values.
 *
 * <p>Absent components map to zero/false/empty defaults.
 */
public final class ItemDescriptor {

    private final InventorySlot slot;
    private final Identifier itemId;
    private final int count;
    private final int damage;
    private final int maxDamage;
    private final Set<ItemCapability> capabilities;
    private final Optional<EquipmentSlot> equipmentSlot;
    private final int foodNutrition;
    private final float foodSaturation;
    private final boolean alwaysEdible;
    private final int consumeTicks;
    private final boolean consumableWhenFull;
    private final double attackDamage;
    private final double attackSpeed;
    private final int cooldownTicks;
    private final double entityReach;
    private final double armor;
    private final double armorToughness;
    private final int protectionLevel;
    private final int sharpnessLevel;
    private final boolean mending;
    private final boolean empty;

    private ItemDescriptor(Builder builder) {
        this.slot = builder.slot;
        this.itemId = builder.itemId;
        this.count = builder.count;
        this.damage = builder.damage;
        this.maxDamage = builder.maxDamage;
        this.capabilities = builder.capabilities.isEmpty()
                ? Set.of()
                : Collections.unmodifiableSet(EnumSet.copyOf(builder.capabilities));
        this.equipmentSlot = builder.equipmentSlot;
        this.foodNutrition = builder.foodNutrition;
        this.foodSaturation = builder.foodSaturation;
        this.alwaysEdible = builder.alwaysEdible;
        this.consumeTicks = builder.consumeTicks;
        this.consumableWhenFull = builder.consumableWhenFull;
        this.attackDamage = builder.attackDamage;
        this.attackSpeed = builder.attackSpeed;
        this.cooldownTicks = builder.cooldownTicks;
        this.entityReach = builder.entityReach;
        this.armor = builder.armor;
        this.armorToughness = builder.armorToughness;
        this.protectionLevel = builder.protectionLevel;
        this.sharpnessLevel = builder.sharpnessLevel;
        this.mending = builder.mending;
        this.empty = builder.empty;
    }

    /**
     * Empty-slot descriptor with safe defaults.
     */
    public static ItemDescriptor empty(InventorySlot slot) {
        return new Builder(Objects.requireNonNull(slot, "slot")).empty(true).build();
    }

    /**
     * Builder for the given source slot.
     */
    public static Builder builder(InventorySlot slot) {
        return new Builder(Objects.requireNonNull(slot, "slot"));
    }

    public InventorySlot slot() {
        return slot;
    }

    public Identifier itemId() {
        return itemId;
    }

    public int count() {
        return count;
    }

    public int damage() {
        return damage;
    }

    public int maxDamage() {
        return maxDamage;
    }

    public Set<ItemCapability> capabilities() {
        return capabilities;
    }

    public Optional<EquipmentSlot> equipmentSlot() {
        return equipmentSlot;
    }

    public int foodNutrition() {
        return foodNutrition;
    }

    public float foodSaturation() {
        return foodSaturation;
    }

    public boolean alwaysEdible() {
        return alwaysEdible;
    }

    public int consumeTicks() {
        return consumeTicks;
    }

    public boolean consumableWhenFull() {
        return consumableWhenFull;
    }

    public double attackDamage() {
        return attackDamage;
    }

    public double attackSpeed() {
        return attackSpeed;
    }

    public int cooldownTicks() {
        return cooldownTicks;
    }

    public double entityReach() {
        return entityReach;
    }

    public double armor() {
        return armor;
    }

    public double armorToughness() {
        return armorToughness;
    }

    public int protectionLevel() {
        return protectionLevel;
    }

    public int sharpnessLevel() {
        return sharpnessLevel;
    }

    /** True when the stack carries Mending at level 1 or higher. */
    public boolean mending() {
        return mending;
    }

    public boolean empty() {
        return empty;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ItemDescriptor that)) {
            return false;
        }
        return empty == that.empty
                && count == that.count
                && damage == that.damage
                && maxDamage == that.maxDamage
                && foodNutrition == that.foodNutrition
                && Float.compare(foodSaturation, that.foodSaturation) == 0
                && alwaysEdible == that.alwaysEdible
                && consumeTicks == that.consumeTicks
                && consumableWhenFull == that.consumableWhenFull
                && Double.compare(attackDamage, that.attackDamage) == 0
                && Double.compare(attackSpeed, that.attackSpeed) == 0
                && cooldownTicks == that.cooldownTicks
                && Double.compare(entityReach, that.entityReach) == 0
                && Double.compare(armor, that.armor) == 0
                && Double.compare(armorToughness, that.armorToughness) == 0
                && protectionLevel == that.protectionLevel
                && sharpnessLevel == that.sharpnessLevel
                && mending == that.mending
                && slot.equals(that.slot)
                && Objects.equals(itemId, that.itemId)
                && capabilities.equals(that.capabilities)
                && equipmentSlot.equals(that.equipmentSlot);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slot, itemId, count, damage, maxDamage, capabilities, equipmentSlot,
                foodNutrition, foodSaturation, alwaysEdible, consumeTicks, consumableWhenFull,
                attackDamage, attackSpeed, cooldownTicks, entityReach, armor, armorToughness,
                protectionLevel, sharpnessLevel, mending, empty);
    }

    /** Mutable builder; the built descriptor is a defensive snapshot. */
    public static final class Builder {
        private final InventorySlot slot;
        private Identifier itemId;
        private int count;
        private int damage;
        private int maxDamage;
        private Set<ItemCapability> capabilities = EnumSet.noneOf(ItemCapability.class);
        private Optional<EquipmentSlot> equipmentSlot = Optional.empty();
        private int foodNutrition;
        private float foodSaturation;
        private boolean alwaysEdible;
        private int consumeTicks;
        private boolean consumableWhenFull = true;
        private double attackDamage;
        private double attackSpeed;
        private int cooldownTicks;
        private double entityReach;
        private double armor;
        private double armorToughness;
        private int protectionLevel;
        private int sharpnessLevel;
        private boolean mending;
        private boolean empty;

        private Builder(InventorySlot slot) {
            this.slot = slot;
        }

        public Builder itemId(Identifier itemId) {
            this.itemId = itemId;
            return this;
        }

        public Builder count(int count) {
            this.count = Math.max(0, count);
            return this;
        }

        public Builder damage(int damage) {
            this.damage = Math.max(0, damage);
            return this;
        }

        public Builder maxDamage(int maxDamage) {
            this.maxDamage = Math.max(0, maxDamage);
            return this;
        }

        public Builder capabilities(Set<ItemCapability> capabilities) {
            this.capabilities = capabilities == null || capabilities.isEmpty()
                    ? EnumSet.noneOf(ItemCapability.class)
                    : EnumSet.copyOf(capabilities);
            return this;
        }

        public Builder equipmentSlot(Optional<EquipmentSlot> equipmentSlot) {
            this.equipmentSlot = equipmentSlot == null ? Optional.empty() : equipmentSlot;
            return this;
        }

        public Builder equipmentSlot(EquipmentSlot equipmentSlot) {
            this.equipmentSlot = Optional.ofNullable(equipmentSlot);
            return this;
        }

        public Builder foodNutrition(int foodNutrition) {
            this.foodNutrition = Math.max(0, foodNutrition);
            return this;
        }

        public Builder foodSaturation(float foodSaturation) {
            this.foodSaturation = Math.max(0.0f, foodSaturation);
            return this;
        }

        public Builder alwaysEdible(boolean alwaysEdible) {
            this.alwaysEdible = alwaysEdible;
            return this;
        }

        public Builder consumeTicks(int consumeTicks) {
            this.consumeTicks = Math.max(0, consumeTicks);
            return this;
        }

        public Builder consumableWhenFull(boolean consumableWhenFull) {
            this.consumableWhenFull = consumableWhenFull;
            return this;
        }

        public Builder attackDamage(double attackDamage) {
            this.attackDamage = attackDamage;
            return this;
        }

        public Builder attackSpeed(double attackSpeed) {
            this.attackSpeed = attackSpeed;
            return this;
        }

        public Builder cooldownTicks(int cooldownTicks) {
            this.cooldownTicks = Math.max(0, cooldownTicks);
            return this;
        }

        public Builder entityReach(double entityReach) {
            this.entityReach = Math.max(0.0, entityReach);
            return this;
        }

        public Builder armor(double armor) {
            this.armor = Math.max(0.0, armor);
            return this;
        }

        public Builder armorToughness(double armorToughness) {
            this.armorToughness = Math.max(0.0, armorToughness);
            return this;
        }

        public Builder protectionLevel(int protectionLevel) {
            this.protectionLevel = Math.max(0, protectionLevel);
            return this;
        }

        public Builder sharpnessLevel(int sharpnessLevel) {
            this.sharpnessLevel = Math.max(0, sharpnessLevel);
            return this;
        }

        public Builder mending(boolean mending) {
            this.mending = mending;
            return this;
        }

        public Builder empty(boolean empty) {
            this.empty = empty;
            return this;
        }

        public ItemDescriptor build() {
            return new ItemDescriptor(this);
        }
    }
}
