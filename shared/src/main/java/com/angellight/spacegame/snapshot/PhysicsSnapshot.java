package com.angellight.spacegame.snapshot;

import java.util.OptionalDouble;
import com.angellight.spacegame.math.InertiaTensor;

/** Frozen center-of-mass state in world axes. Inertia remains in body-local axes. */
public record PhysicsSnapshot(double mass, double gravitationalMass, SnapshotVector position, SnapshotVector velocity,
        SnapshotVector acceleration, SnapshotVector appliedForce, SnapshotVector momentum, SnapshotRotation orientation,
        SnapshotVector angularVelocity, SnapshotVector angularAcceleration, SnapshotVector torque, SnapshotVector angularMomentum,
        InertiaTensor inertia, OptionalDouble surfaceRadius) implements SnapshotComponent {
}
