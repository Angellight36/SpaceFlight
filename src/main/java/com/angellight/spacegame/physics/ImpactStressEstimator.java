package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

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
     *
     * @param materialA structural material of the first body, or {@code null} if it does not participate in damage
     * @param materialB structural material of the second body, or {@code null} if it does not participate in
     *     damage
     * @param normalImpulseNewtonSeconds nonnegative magnitude of the impulse along the contact normal, in N·s
     * @param tangentialImpulseNewtonSeconds nonnegative magnitude of the friction impulse along the contact
     *     tangent, in N·s
     * @return average normal and tangential forces, contact duration and area, and resultant stress
     * @throws IllegalArgumentException if both materials are absent, an impulse is negative or nonfinite, or the
     *     result is nonfinite
     * @see StructuralMaterial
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

    /**
     * Average impact force and stress over an assumed deformation time and contact area.
     *
     * @param durationSeconds longer of the participating materials' hypothetical impact durations, in seconds
     * @param effectiveContactAreaSquareMeters smaller configured contact area, in m²
     * @param normalForceNewtons magnitude of the average force along the contact normal, in newtons
     * @param tangentialForceNewtons magnitude of the average friction force along the contact tangent, in newtons
     * @param stressPascals nonnegative average structural stress in pascals
     */
    public record Estimate(double durationSeconds, double effectiveContactAreaSquareMeters, double normalForceNewtons, double tangentialForceNewtons, double stressPascals) { }
}
