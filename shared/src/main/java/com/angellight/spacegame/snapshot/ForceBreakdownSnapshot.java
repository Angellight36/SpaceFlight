package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Immutable, independently refreshed diagnostics with their own publication stamp and force-sampling phase.
 *
 * @param context shared simulation time, environment and update metadata for the publication
 * @param observed identity of the body whose force and acceleration are being explained
 * @param reference identity of the selected reference body, empty in universe-relative inspection
 * @param sampleSimulationSeconds simulated time in seconds of the forces used by this breakdown
 * @param preparedPhase whether a recorded pre-integration sample supplied the inputs
 * @param contributions copied list of individually reported sources and their projected effects
 * @param totalGravity sum of all reconstructed gravitational contributions
 * @param centralGravity reference-body attraction and its backreaction in the observed-reference pair
 * @param externalGravity gravitational contributions outside the selected pair
 * @param noncentralTotal sum of effects outside the central gravity term, including applied forces
 * @param recordedTotal net forces from the recorded integration phase, when available
 * @param gravityEvaluations number of gravitational pair evaluations used for this breakdown
 */
public record ForceBreakdownSnapshot(SnapshotContext context, EntityIdentity observed, Optional<EntityIdentity> reference, double sampleSimulationSeconds, boolean preparedPhase, List<Contribution> contributions, Contribution totalGravity, Contribution centralGravity, Contribution externalGravity, Contribution noncentralTotal, Optional<Contribution> recordedTotal, int gravityEvaluations) {
    /**
     * Captures force diagnostics for one observation and freezes the contribution list.
     *
     * @param context shared simulation time, environment and update metadata for the publication
     * @param observed identity of the body whose force and acceleration are being explained
     * @param reference identity of the selected reference body, empty in universe-relative inspection
     * @param sampleSimulationSeconds simulated time in seconds of the forces used by this breakdown
     * @param preparedPhase whether a recorded pre-integration sample supplied the inputs
     * @param contributions copied list of individually reported sources and their projected effects
     * @param totalGravity sum of all reconstructed gravitational contributions
     * @param centralGravity reference-body attraction and its backreaction in the observed-reference pair
     * @param externalGravity gravitational contributions outside the selected pair
     * @param noncentralTotal sum of effects outside the central gravity term, including applied forces
     * @param recordedTotal net forces from the recorded integration phase, when available
     * @param gravityEvaluations number of gravitational pair evaluations used for this breakdown
     */
    public ForceBreakdownSnapshot {
        contributions = List.copyOf(contributions);
    }

    /** The observed body's backreaction on the reference belongs to the central pair, not external perturbations. */
    public enum Kind {
        /** Attraction on the observed body from the selected reference. */
        REFERENCE_GRAVITY,
        /** Attraction on the reference body from the observed body. */
        OBSERVED_BACKREACTION,
        /** Attraction from a source outside the observed-reference pair. */
        EXTERNAL_GRAVITY,
        /** Applied engine thrust. */
        PROPULSION,
        /** Applied force left after accounting for known sources. */
        OTHER_APPLIED,
        /** Aggregate of individual contributions. */
        SUMMARY
    }

    /** Reconstructed source forces are never historical per-source measurements; residuals are not individual identified forces. */
    public enum Origin {
        /** Contribution recomputed from frozen source and body state. */
        RECONSTRUCTED,
        /** Contribution captured from prepared or reported forces. */
        RECORDED,
        /** Residual inferred by subtracting known forces from a recorded total. */
        INFERRED_RESIDUAL
    }

    /**
     * Signed outward radial, counterclockwise tangent and velocity-aligned acceleration; undefined axes stay absent.
     *
     * @param radial relative acceleration along the outward radial axis, if the axis is defined
     * @param tangential relative acceleration along the radial axis rotated counterclockwise, if defined
     * @param alongVelocity relative acceleration projected along relative velocity, if speed is nonzero
     */
    public record Projections(OptionalDouble radial, OptionalDouble tangential, OptionalDouble alongVelocity) {
    }

    /**
     * Forces are actual forces on each body; relative acceleration is a difference, not an invented relative force.
     *
     * @param label description displayed in the force readout
     * @param source identity of the individual force source, empty for contributions without a source entity
     * @param kind physical category of the contribution
     * @param origin whether this value came from recording, calculation or residual inference
     * @param observedForce contribution on the observed body in newtons
     * @param referenceForce contribution on the reference body in newtons
     * @param observedAcceleration acceleration contributed to the observed body in m/s²
     * @param referenceAcceleration acceleration contributed to the reference body in m/s²
     * @param relativeAcceleration observed contribution minus the reference contribution, in m/s²
     * @param projections components of relative acceleration along the available diagnostic axes
     */
    public record Contribution(String label, Optional<EntityIdentity> source, Kind kind, Origin origin, SnapshotVector observedForce, SnapshotVector referenceForce, SnapshotVector observedAcceleration, SnapshotVector referenceAcceleration, SnapshotVector relativeAcceleration, Projections projections) {
    }
}
