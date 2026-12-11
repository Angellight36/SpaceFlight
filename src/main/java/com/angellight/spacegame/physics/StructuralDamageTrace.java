package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.List;

/** Receives opt-in observations from the exact structural damage calculation boundaries. */
public interface StructuralDamageTrace {
    /** {@return whether this capture records structural calculations for the given body} */
    boolean recordsBody(long bodyId);

    /** Records one completed continuous-load solver segment with the loads actually applied. */
    void recordContinuous(long tick, int subdivision, int segment, PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, double characteristicLengthMeters, double effectiveAreaSquareMeters, List<StructuralLoad> activeLoads, StructuralIntegrity.ContinuousTrace damage);

    /** Records one coincident impact batch and the estimates actually passed to damage evaluation. */
    void recordImpacts(long tick, int subdivision, int segment, PhysicalBody body, StructuralIntegrity.ImpactTrace damage);
}
