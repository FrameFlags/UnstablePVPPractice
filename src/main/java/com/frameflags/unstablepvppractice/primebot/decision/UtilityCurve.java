package com.frameflags.unstablepvppractice.primebot.decision;

/**
 * Pure response-curve math for utility scoring.
 *
 * <p>Every function maps an input to {@code [0, 1]} and is deterministic,
 * NaN-safe and allocation-free. Domain data (distance, health fractions,
 * severities) is converted into curve space here, never inside goals, so a
 * goal reads as a short product of named factors and stays auditable.
 *
 * <p>NaN or infinite inputs collapse to 0.0 — a goal that cannot read a value
 * scores neutral rather than poisoning the selector with garbage.
 */
public final class UtilityCurve {

    private UtilityCurve() {}

    /** Clamps to {@code [0, 1]}; NaN and infinities collapse to 0. */
    public static double clamp01(double value) {
        if (Double.isNaN(value)) return 0.0;
        if (value <= 0.0) return 0.0;
        if (value >= 1.0) return 1.0;
        return value;
    }

    /** Identity inside {@code [0, 1]}. */
    public static double linear(double x) {
        return clamp01(x);
    }

    /** 1 at {@code x <= 0}, falling to 0 at {@code x >= 1}. */
    public static double inverseLinear(double x) {
        return 1.0 - clamp01(x);
    }

    /** Ease-in: slow start, quadratic growth. */
    public static double quadratic(double x) {
        double c = clamp01(x);
        return c * c;
    }

    /** Ease-in-out: {@code 3x^2 - 2x^3}, zero derivative at both ends. */
    public static double smoothstep(double x) {
        double c = clamp01(x);
        return c * c * (3.0 - 2.0 * c);
    }

    /** 0 at or below {@code start}, 1 at or above {@code end}. */
    public static double ramp(double x, double start, double end) {
        if (Double.isNaN(x)) return 0.0;
        if (end <= start) return x >= end ? 1.0 : 0.0;
        return smoothstep((x - start) / (end - start));
    }

    /** Mirror of {@link #ramp}: 1 at or below {@code start}, 0 at or above {@code end}. */
    public static double inverseRamp(double x, double start, double end) {
        return 1.0 - ramp(x, start, end);
    }

    /**
     * Trapezoid: 0 outside {@code [a, d]}, eased rise {@code a -> b}, full
     * plateau {@code b -> c}, eased fall {@code c -> d}.
     */
    public static double trapezoid(double x, double a, double b, double c, double d) {
        if (Double.isNaN(x)) return 0.0;
        double rising = ramp(x, a, b);
        double falling = inverseRamp(x, c, d);
        return clamp01(Math.min(rising, falling));
    }

    /** Logistic sigmoid centered on {@code midpoint}; {@code steepness > 0}. */
    public static double logistic(double x, double midpoint, double steepness) {
        if (Double.isNaN(x)) return 0.0;
        double s = Math.max(1e-6, Math.abs(steepness));
        return clamp01(1.0 / (1.0 + Math.exp(-(x - midpoint) / s)));
    }

    /** Product of factors, each clamped to {@code [0, 1]}; short-circuits on zero. */
    public static double product(double... factors) {
        if (factors == null || factors.length == 0) return 0.0;
        double result = 1.0;
        for (double factor : factors) {
            result *= clamp01(factor);
            if (result <= 0.0) return 0.0;
        }
        return clamp01(result);
    }
}
