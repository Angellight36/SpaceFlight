package com.angellight.spacegame.navigation;

import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * Immutable navigation measurements and estimates for one snapshot. Velocity fields distinguish universe,
 * inertial-relative and rotating-surface-relative motion from the selected display representation.
 */
public record NavigationReadout(SnapshotVector relativePosition, SnapshotVector displayedVelocity, SnapshotVector universeVelocity, Optional<SnapshotVector> targetRelativeInertialVelocity, Optional<SnapshotVector> targetSurfaceRelativeVelocity, OptionalDouble inertialRadialVelocity, OptionalDouble inertialTangentialVelocity, OptionalDouble surfaceRadialVelocity, OptionalDouble surfaceTangentialVelocity, OptionalDouble distance, OptionalDouble surfaceClearance, OptionalDouble relativeSpeed, OptionalDouble radialVelocity, OptionalDouble closingSpeed, OptionalDouble tangentialVelocity, OptionalDouble timeToClosestApproach, OptionalDouble closestApproachDistance, OptionalDouble timeToSurfaceIntersection, OptionalDouble idealBrakingDistance, OptionalDouble idealBrakingTime, OptionalDouble turnAndBrakeDistance, boolean brakingWarning) {
}
