package com.angellight.spacegame.navigation;

import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.SnapshotVector;

/** Immutable measured and predicted navigation values for one observation. */
public record NavigationReadout(SnapshotVector relativePosition, SnapshotVector displayedVelocity, OptionalDouble distance, OptionalDouble surfaceClearance, OptionalDouble relativeSpeed, OptionalDouble radialVelocity, OptionalDouble closingSpeed, OptionalDouble tangentialVelocity, OptionalDouble timeToClosestApproach, OptionalDouble closestApproachDistance, OptionalDouble timeToSurfaceIntersection, OptionalDouble idealBrakingDistance, OptionalDouble idealBrakingTime, OptionalDouble turnAndBrakeDistance, boolean brakingWarning) {
}
