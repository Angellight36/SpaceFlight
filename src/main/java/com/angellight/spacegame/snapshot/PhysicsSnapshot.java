package com.angellight.spacegame.snapshot;

import java.util.OptionalDouble;

/** Physical state in SI units; force, acceleration and torque are the last prepared values before contact impulses. */
public record PhysicsSnapshot(double mass, double gravitationalMass, SnapshotVector position, SnapshotVector velocity, SnapshotVector acceleration, SnapshotVector appliedForce, SnapshotVector momentum, double heading, double angularVelocity, double angularAcceleration, double torque, double angularMomentum, double momentOfInertia, OptionalDouble collisionRadius) implements SnapshotComponent {
}
