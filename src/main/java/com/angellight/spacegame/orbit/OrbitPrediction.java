package com.angellight.spacegame.orbit;

import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Two-body prediction from one captured relative state; unavailable elements are explicit rather than NaN or infinity. */
public record OrbitPrediction(OrbitType type, TrajectoryClass classification, SnapshotVector relativePosition, SnapshotVector relativeVelocity, OptionalDouble gravitationalParameter, double clearanceRadius, Optional<OrbitalElements> elements) {
}
