package com.frameflags.unstablepvppractice.primebot.recording;

import java.util.List;
import java.util.Objects;

/**
 * One per-tick row of a recording.
 *
 * <p>{@code tick} is session-relative and starts at zero. {@code gameTime} is
 * the server tick, kept so a recording can be aligned with traces and duel
 * results. The four-frame window used by the Phase 28 trainer is built by
 * stacking four consecutive rows for the same participant; history is not
 * duplicated inside each row.
 *
 * <p>{@code damage} holds every damage application the victim received during
 * the tick, because a blocked hit and a missed swing otherwise look identical
 * in the action flags.
 */
public record CombatSample(
        int tick,
        long gameTime,
        String name,
        String kind,
        String profile,
        String kit,
        SelfState self,
        OpponentState opponent,
        CombatAction action,
        List<DamageState> damage,
        HazardState hazard) {

    public CombatSample {
        if (tick < 0) {
            throw new IllegalArgumentException("tick must be non-negative, got " + tick);
        }
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(kit, "kit");
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(opponent, "opponent");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(damage, "damage");
        for (DamageState event : damage) {
            Objects.requireNonNull(event, "damage event");
        }
        damage = List.copyOf(damage);
    }

    /** Returns a copy with the action filled in at the end of the tick. */
    public CombatSample withAction(CombatAction action) {
        return new CombatSample(tick, gameTime, name, kind, profile, kit,
                self, opponent, action, damage, hazard);
    }

    /** Returns a copy with the tick's damage events attached. */
    public CombatSample withDamage(List<DamageState> damage) {
        return new CombatSample(tick, gameTime, name, kind, profile, kit,
                self, opponent, action, damage, hazard);
    }

    /** Returns a copy with the hazard plan published later in the tick. */
    public CombatSample withHazard(HazardState hazard) {
        return new CombatSample(tick, gameTime, name, kind, profile, kit,
                self, opponent, action, damage, hazard);
    }
}
