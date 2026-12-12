package com.angellight.spacegame.orbit;

import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * Two-body prediction from one captured relative state; unavailable elements are explicit rather than NaN or infinity.
 *
 * @param type geometric form derived from the captured position and velocity
 * @param classification future trajectory disposition, including whether it intersects the reference surface
 * @param relativePosition inertial displacement in the prediction axes, in meters
 * @param relativeVelocity inertial velocity difference in the prediction axes, in m/s
 * @param gravitationalParameter relative attraction parameter in m³/s² when available
 * @param clearanceRadius combined bounding radius in meters used to classify surface intersections
 * @param elements conic parameters when the state defines them
 */
public record OrbitPrediction(OrbitType type, TrajectoryClass classification, SnapshotVector relativePosition, SnapshotVector relativeVelocity, OptionalDouble gravitationalParameter, double clearanceRadius, Optional<OrbitalElements> elements) {
}
