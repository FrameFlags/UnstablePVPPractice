package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.combat.WindChargeLead;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindChargeLeadTest {

    @Test
    void stationaryTargetIsAimedAtDirectly() {
        WindChargeLead.Aim aim = WindChargeLead.solve(
                0, 0, 0, 10, 0, 0, 0, 0, 0, WindChargeLead.WIND_CHARGE_SPEED);
        assertEquals(10.0, aim.x(), 1.0e-6);
        assertEquals(0.0, aim.y(), 1.0e-6);
        assertEquals(0.0, aim.z(), 1.0e-6);
        assertEquals(10.0 / WindChargeLead.WIND_CHARGE_SPEED, aim.ticks(), 1.0e-6);
    }

    @Test
    void movingTargetIsLedByItsVelocity() {
        // Target runs away along +x at 0.3 blocks/tick from 10 blocks out.
        WindChargeLead.Aim aim = WindChargeLead.solve(
                0, 0, 0, 10, 0, 0, 0.3, 0, 0, WindChargeLead.WIND_CHARGE_SPEED);
        assertTrue(aim.x() > 10.0, "aim must be ahead of the target");
        assertEquals(0.0, aim.y(), 1.0e-6);
        // The aim point must be reachable in the solved time.
        double distance = Math.sqrt(aim.x() * aim.x() + aim.z() * aim.z());
        assertEquals(distance, aim.ticks() * WindChargeLead.WIND_CHARGE_SPEED, 1.0e-3);
    }

    @Test
    void nonPositiveSpeedFallsBackToCurrentPosition() {
        WindChargeLead.Aim aim = WindChargeLead.solve(
                0, 0, 0, 5, 5, 5, 1, 1, 1, 0.0);
        assertEquals(5.0, aim.x(), 1.0e-6);
        assertEquals(5.0, aim.y(), 1.0e-6);
        assertEquals(5.0, aim.z(), 1.0e-6);
    }
}
