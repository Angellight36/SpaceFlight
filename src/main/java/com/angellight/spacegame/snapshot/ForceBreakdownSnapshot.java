package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/** Immutable, independently refreshed diagnostics with their own publication stamp and force-sampling phase. */
public record ForceBreakdownSnapshot(SnapshotContext context, EntityIdentity observed, Optional<EntityIdentity> reference, double sampleSimulationSeconds, boolean preparedPhase, List<Contribution> contributions, Contribution totalGravity, Contribution centralGravity, Contribution externalGravity, Contribution noncentralTotal, Optional<Contribution> recordedTotal, int gravityEvaluations) {
    public ForceBreakdownSnapshot {
        contributions = List.copyOf(contributions);
    }

    /** The observed body's backreaction on the reference belongs to the central pair, not external perturbations. */
    public enum Kind { REFERENCE_GRAVITY, OBSERVED_BACKREACTION, EXTERNAL_GRAVITY, PROPULSION, OTHER_APPLIED, SUMMARY }

    /** Reconstructed source forces are never historical per-source measurements; residuals are not individual identified forces. */
    public enum Origin { RECONSTRUCTED, RECORDED, INFERRED_RESIDUAL }

    /** Signed outward radial, counterclockwise tangent and velocity-aligned acceleration; undefined axes stay absent. */
    public record Projections(OptionalDouble radial, OptionalDouble tangential, OptionalDouble alongVelocity) {
    }

    /** Forces are actual forces on each body; relative acceleration is a difference, not an invented relative force. */
    public record Contribution(String label, Optional<EntityIdentity> source, Kind kind, Origin origin, SnapshotVector observedForce, SnapshotVector referenceForce, SnapshotVector observedAcceleration, SnapshotVector referenceAcceleration, SnapshotVector relativeAcceleration, Projections projections) {
    }
}
