package com.angellight.spacegame.snapshot;

/** Loads captured before the final integration substep, in world axes. */
public record ForceSampleSnapshot(double simulationSeconds, double mass, double gravitationalMass, SnapshotVector position,
        SnapshotVector velocity, SnapshotVector force, SnapshotVector torque, SnapshotVector propulsion) implements SnapshotComponent {
}
