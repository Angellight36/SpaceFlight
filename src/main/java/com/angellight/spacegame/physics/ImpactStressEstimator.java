package com.angellight.spacegame.physics;

/**
 * Estimates average hypothetical impact stress without changing rigid collision response.
 * The game collision geometry is two-dimensional, so configured effective areas represent an
 * assumed physical contact patch in square meters. The shared patch is the smaller configured
 * area, normal and tangential stresses combine by their orthogonal resultant, and the result is
 * an average force estimate rather than an exact peak-force prediction.
 */
public final class ImpactStressEstimator {
    private ImpactStressEstimator() { }

    /**
     * Converts a resolved normal and tangential impulse into an average stress estimate. The
     * longer configured material duration is used; the smaller configured effective contact area
     * is shared by both bodies so the estimated contact patch is conservative. A null material
     * represents a body that does not participate in structural damage.
     */
    public static Estimate estimate(StructuralMaterial materialA, StructuralMaterial materialB, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds) {
        if (materialA == null && materialB == null) {
            throw new IllegalArgumentException("At least one material must participate in structural damage");
        }
        validateImpulse(normalImpulseNewtonSeconds, "Normal impulse");
        validateImpulse(tangentialImpulseNewtonSeconds, "Tangential impulse");
        StructuralMaterial configuredA = materialA == null ? materialB : materialA;
        StructuralMaterial configuredB = materialB == null ? materialA : materialB;
        double duration = Math.max(configuredA.estimatedImpactDurationSeconds(), configuredB.estimatedImpactDurationSeconds());
        double area = Math.min(configuredA.effectiveContactAreaSquareMeters(), configuredB.effectiveContactAreaSquareMeters());
        double normalForce = normalImpulseNewtonSeconds / duration;
        double tangentialForce = tangentialImpulseNewtonSeconds / duration;
        double stress = Math.hypot(normalForce, tangentialForce) / area;
        if (!Double.isFinite(stress)) {
            throw new IllegalArgumentException("Estimated impact stress is outside the finite numeric range");
        }
        return new Estimate(duration, area, normalForce, tangentialForce, stress);
    }

    private static void validateImpulse(double impulse, String name) {
        if (!Double.isFinite(impulse) || impulse < 0) {
            throw new IllegalArgumentException(name + " magnitude must be finite and nonnegative");
        }
    }

    /** Average impact force and stress in SI units; this is not a peak-force calculation. */
    public record Estimate(double durationSeconds, double effectiveContactAreaSquareMeters, double normalForceNewtons, double tangentialForceNewtons, double stressPascals) { }
}
