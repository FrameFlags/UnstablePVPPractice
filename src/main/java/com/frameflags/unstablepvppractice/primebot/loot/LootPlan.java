package com.frameflags.unstablepvppractice.primebot.loot;

/**
 * One loot decision: which dropped item to walk to, or none.
 *
 * <p>Primitive-only on purpose. The controller is the only place that touches
 * {@code ItemEntity}; everything downstream of it is a unit-test row.
 *
 * @param active   whether the bot should collect something
 * @param entityId the item entity to walk to, {@code -1} when inactive
 * @param x        item centre X
 * @param y        item centre Y
 * @param z        item centre Z
 * @param distance live distance from the bot's feet to the item, in blocks
 * @param value    capability-derived value, {@code 1.0} useful and {@code 0.25} filler
 */
public record LootPlan(
        boolean active,
        int entityId,
        double x,
        double y,
        double z,
        double distance,
        double value
) {

    /** Nothing worth walking to. */
    public static final LootPlan NONE = new LootPlan(false, -1, 0.0, 0.0, 0.0, 0.0, 0.0);

    public LootPlan {
        if (!active) {
            entityId = -1;
            x = 0.0;
            y = 0.0;
            z = 0.0;
            distance = 0.0;
            value = 0.0;
        } else if (entityId < 0) {
            throw new IllegalArgumentException("active loot plan needs an entity id");
        }
    }

    /** A live target. */
    public static LootPlan target(int entityId, double x, double y, double z,
                                  double distance, double value) {
        return new LootPlan(true, entityId, x, y, z, distance, value);
    }

    /**
     * True when the bot is close enough to walk the last blocks directly.
     * Pathfinding stops at a cell centre; vanilla pickup needs contact.
     */
    public boolean withinApproach(double radius) {
        return active && distance <= radius;
    }
}
