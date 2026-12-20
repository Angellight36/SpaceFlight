package com.angellight.spacegame.navigation;

import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.SnapshotVector;

/** Computes straight-line interception and rendezvous requirements without assuming an instantaneous playable velocity change. */
public final class InterceptionCalculator {
    private InterceptionCalculator() { }

    /**
     * Calculates the departure velocity needed to reach a linearly moving target at the requested time.
     * Rendezvous additionally reports the end impulse needed to match target velocity. Feasibility only
     * compares the summed ideal delta-v magnitude with thrust acceleration time; it ignores gravity and turn limits.
     *
     * @param shipPosition ship origin in the common inertial frame, in meters
     * @param shipVelocity current ship velocity in the common inertial frame, in m/s
     * @param targetPosition current target origin in the same inertial frame, in meters
     * @param targetVelocity target velocity held constant for this estimate, in m/s
     * @param seconds positive finite arrival horizon in simulated seconds
     * @param maximumAcceleration available ship acceleration in m/s², with zero representing no propulsion
     * @param rendezvous whether to include matching the target's velocity at arrival
     * @return idealized intercept and thrust-time estimate, or an empty optional for invalid or unrepresentable
     *     inputs
     */
    public static Optional<InterceptionSolution> calculate(SnapshotVector shipPosition, SnapshotVector shipVelocity, SnapshotVector targetPosition, SnapshotVector targetVelocity, double seconds, double maximumAcceleration, boolean rendezvous) {
        if (!valid(shipPosition) || !valid(shipVelocity) || !valid(targetPosition) || !valid(targetVelocity) || !Double.isFinite(seconds) || seconds <= 0 || !Double.isFinite(maximumAcceleration) || maximumAcceleration < 0) {
            return Optional.empty();
        }
        SnapshotVector predicted = new SnapshotVector(targetPosition.x() + targetVelocity.x() * seconds, targetPosition.y() + targetVelocity.y() * seconds, targetPosition.z() + targetVelocity.z() * seconds);
        SnapshotVector requiredVelocity = new SnapshotVector((predicted.x() - shipPosition.x()) / seconds, (predicted.y() - shipPosition.y()) / seconds, (predicted.z() - shipPosition.z()) / seconds);
        SnapshotVector departureDelta = new SnapshotVector(requiredVelocity.x() - shipVelocity.x(), requiredVelocity.y() - shipVelocity.y(), requiredVelocity.z() - shipVelocity.z());
        SnapshotVector arrivalDelta = rendezvous ? new SnapshotVector(targetVelocity.x() - requiredVelocity.x(), targetVelocity.y() - requiredVelocity.y(), targetVelocity.z() - requiredVelocity.z()) : SnapshotVector.ZERO;
        if (!valid(predicted) || !valid(requiredVelocity) || !valid(departureDelta) || !valid(arrivalDelta)) {
            return Optional.empty();
        }
        double initialMagnitude = departureDelta.length();
        double arrivalMagnitude = arrivalDelta.length();
        double totalDelta = rendezvous ? initialMagnitude + arrivalMagnitude : initialMagnitude;
        if (!Double.isFinite(totalDelta)) {
            return Optional.empty();
        }
        double thrustTime = maximumAcceleration > 0 ? totalDelta / maximumAcceleration : totalDelta == 0 ? 0 : Double.POSITIVE_INFINITY;
        OptionalDouble estimate = Double.isFinite(thrustTime) ? OptionalDouble.of(thrustTime) : OptionalDouble.empty();
        SnapshotVector direction = initialMagnitude > 0 ? new SnapshotVector(departureDelta.x() / initialMagnitude, departureDelta.y() / initialMagnitude, departureDelta.z() / initialMagnitude) : SnapshotVector.ZERO;
        return Optional.of(new InterceptionSolution(predicted, requiredVelocity, departureDelta, direction, arrivalDelta, estimate, thrustTime <= seconds));
    }

    private static boolean valid(SnapshotVector vector) { return vector.isFinite(); }
}
