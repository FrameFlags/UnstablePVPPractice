package com.frameflags.unstablepvppractice;

import com.frameflags.unstablepvppractice.primebot.combat.IncomingDive;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncomingDiveTest {
    private static final double SELF_X = 0.0;
    private static final double SELF_Y = 64.0;
    private static final double SELF_Z = 0.0;

    private static boolean predicts(double tx, double ty, double tz,
                                    double vx, double vy, double vz) {
        return IncomingDive.predicts(SELF_X, SELF_Y, SELF_Z, tx, ty, tz, vx, vy, vz);
    }

    @Test
    void directDiveIsDetected() {
        assertTrue(predicts(2.0, 75.0, 0.0, -0.1, -0.6, 0.0));
    }

    @Test
    void overheadDiveIsDetected() {
        assertTrue(predicts(0.3, 75.0, 0.0, 0.0, -0.6, 0.0));
    }

    @Test
    void ordinaryJumpDownIsIgnored() {
        assertFalse(predicts(1.0, 66.0, 0.0, 0.0, -0.5, 0.0));
    }

    @Test
    void descendingAwayIsIgnored() {
        assertFalse(predicts(2.0, 75.0, 0.0, 0.5, -0.6, 0.0));
    }

    @Test
    void risingTargetIsIgnored() {
        assertFalse(predicts(2.0, 75.0, 0.0, 0.0, 0.2, 0.0));
    }

    @Test
    void farTargetIsIgnored() {
        assertFalse(predicts(20.0, 80.0, 0.0, -0.5, -0.6, 0.0));
    }
}
