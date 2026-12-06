package com.angellight.spacegame.navigation;

import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.SnapshotVector;

/** Constant-velocity intercept or rendezvous requirements under a two-impulse idealization. */
public record InterceptionSolution(SnapshotVector predictedTargetPosition, SnapshotVector requiredArrivalVelocity, SnapshotVector requiredInitialDeltaVelocity, SnapshotVector departureDirection, SnapshotVector arrivalDeltaVelocity, OptionalDouble minimumThrustTime, boolean feasibleWithinWindow) {
}
