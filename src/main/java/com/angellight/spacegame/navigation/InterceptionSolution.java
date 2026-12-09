package com.angellight.spacegame.navigation;

import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * Constant-velocity intercept or rendezvous requirements under a two-impulse idealization.
 *
 * @param predictedTargetPosition target position extrapolated to the requested arrival time, in meters
 * @param requiredArrivalVelocity constant transfer velocity that reaches the predicted target position, in m/s
 * @param requiredInitialDeltaVelocity change from current ship velocity to transfer velocity, in m/s
 * @param departureDirection unit direction of the departure change, or zero if no initial change is required
 * @param arrivalDeltaVelocity velocity change in m/s to match the target at arrival, or zero for an intercept-only
 *     request
 * @param minimumThrustTime idealized total full-thrust duration in seconds, if achievable at the given
 *     acceleration
 * @param feasibleWithinWindow whether the estimated thrust duration fits the requested arrival interval
 */
public record InterceptionSolution(SnapshotVector predictedTargetPosition, SnapshotVector requiredArrivalVelocity, SnapshotVector requiredInitialDeltaVelocity, SnapshotVector departureDirection, SnapshotVector arrivalDeltaVelocity, OptionalDouble minimumThrustTime, boolean feasibleWithinWindow) {
}
