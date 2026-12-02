package com.angellight.spacegame.snapshot;

/**
 * Frozen inputs and recorded totals immediately before the final substep's
 * velocity integration. Captured once per outer update, never per source or
 * per substep. This phase precedes PhysicsSnapshot's published position/velocity.
 * Propulsion is the force actually prepared, not a paused/new control command.
 */
public record ForceSampleSnapshot(double simulationSeconds, double mass, double gravitationalMass, SnapshotVector position, SnapshotVector velocity, SnapshotVector force, double torque, SnapshotVector propulsion) implements SnapshotComponent {
}
