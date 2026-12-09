package com.angellight.spacegame.snapshot;

import java.util.OptionalDouble;

/**
 * Physical state in SI units; force, acceleration and torque are the last prepared values before contact impulses.
 *
 * @param mass inertial mass in kilograms
 * @param gravitationalMass mass used for gravitational attraction, in kilograms
 * @param position center-of-mass position in universe coordinates, in meters
 * @param velocity inertial center-of-mass velocity in m/s
 * @param acceleration acceleration measured before impulses, in universe axes and m/s²
 * @param appliedForce recorded net applied force in universe axes, in newtons
 * @param momentum inertial linear momentum in kg·m/s
 * @param heading orientation in radians relative to universe axes
 * @param angularVelocity inertial angular velocity about the center of mass, in rad/s
 * @param angularAcceleration inertial angular acceleration in rad/s²
 * @param torque net torque about the center of mass in N·m
 * @param angularMomentum angular momentum about the center of mass, in kg·m²/s
 * @param momentOfInertia moment of inertia about the center of mass, in kg·m²
 * @param collisionRadius collider bounding radius in meters, empty when there is no collider
 */
public record PhysicsSnapshot(double mass, double gravitationalMass, SnapshotVector position, SnapshotVector velocity, SnapshotVector acceleration, SnapshotVector appliedForce, SnapshotVector momentum, double heading, double angularVelocity, double angularAcceleration, double torque, double angularMomentum, double momentOfInertia, OptionalDouble collisionRadius) implements SnapshotComponent {
}
