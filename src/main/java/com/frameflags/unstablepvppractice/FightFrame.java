package com.frameflags.unstablepvppractice;

/**
 * One analyzed tick of one participant. Derived from the full recording row
 * (which keeps everything) so the analyzer stays pure and unit-testable.
 *
 * @param tick             session tick
 * @param name             participant name
 * @param health           current health
 * @param absorption       absorption hearts
 * @param food             hunger bar
 * @param armorPieces      worn armor pieces
 * @param attackCooldown   vanilla attack charge 0..1
 * @param attack           an attack was executed this tick
 * @param use              an item use was executed this tick
 * @param sprint           sprint input held
 * @param onGround         standing on solid ground
 * @param gliding          elytra deployed
 * @param usingItem        an item use is running
 * @param heldItem         mainhand item id
 * @param opponentDistance distance to the opponent, -1 when none
 * @param yawError         aim yaw error in degrees
 * @param pitchError       aim pitch error in degrees
 * @param damageDealt      damage this participant dealt this tick
 * @param damageTaken      damage this participant took this tick
 * @param blockedHit       a shield absorbed at least one hit this tick
 */
public record FightFrame(
        int tick,
        String name,
        float health,
        float absorption,
        int food,
        int armorPieces,
        float attackCooldown,
        boolean attack,
        boolean use,
        boolean sprint,
        boolean onGround,
        boolean gliding,
        boolean usingItem,
        String heldItem,
        double opponentDistance,
        float yawError,
        float pitchError,
        float damageDealt,
        float damageTaken,
        boolean blockedHit) {

    public FightFrame {
        if (tick < 0) {
            throw new IllegalArgumentException("tick must be non-negative");
        }
        if (name == null) {
            name = "Unknown";
        }
        if (heldItem == null) {
            heldItem = "";
        }
    }
}
