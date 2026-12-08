package com.frameflags.unstablepvppractice.primebot.loot;

import java.util.List;

/**
 * Primitive-only input to {@link LootSolver}: whether the bot can take anything
 * and what is on the ground.
 *
 * <p>Candidates are pre-filtered by the controller (perception radius, live
 * position, pickup delay, nearest eight), so the solver only has to rank them.
 *
 * @param hasInventoryRoom true when at least one main-inventory slot is empty
 * @param candidates       drops worth considering, nearest first
 */
public record LootFacts(boolean hasInventoryRoom, List<Candidate> candidates) {

    public LootFacts {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    /** Nothing to collect. */
    public static LootFacts none() {
        return new LootFacts(false, List.of());
    }

    /**
     * One dropped item as the solver sees it.
     *
     * @param entityId live entity id, used to re-identify the target next tick
     * @param x        item centre X
     * @param y        item centre Y
     * @param z        item centre Z
     * @param distance live distance from the bot's feet, in blocks
     * @param value    capability-derived value
     */
    public record Candidate(
            int entityId,
            double x,
            double y,
            double z,
            double distance,
            double value
    ) {
    }
}
