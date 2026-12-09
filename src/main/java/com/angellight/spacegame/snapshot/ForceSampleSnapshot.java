package com.angellight.spacegame.snapshot;

/**
 * Frozen inputs and recorded totals immediately before the final substep's
 * velocity integration. Captured once per outer update, never per source or
 * per substep. This phase precedes PhysicsSnapshot's published position/velocity.
 * Propulsion is the force actually prepared, not a paused/new control command.
 *
 * @param simulationSeconds elapsed simulated seconds at the sampled phase
 * @param mass inertial mass in kilograms
 * @param gravitationalMass mass used for gravitational attraction, in kilograms
 * @param position center-of-mass position in universe coordinates, in meters
 * @param velocity inertial center-of-mass velocity in m/s
 * @param force recorded world-axis force in newtons
 * @param torque net torque about the center of mass in N·m
 * @param propulsion actually prepared propulsion vector, in newtons and universe axes
 */
public record ForceSampleSnapshot(double simulationSeconds, double mass, double gravitationalMass, SnapshotVector position, SnapshotVector velocity, SnapshotVector force, double torque, SnapshotVector propulsion) implements SnapshotComponent {
}
