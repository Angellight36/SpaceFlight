package com.angellight.spacegame.snapshot;

/** Ship-specific observable state; thrust is the latest requested world-axis control force in newtons. */
public record ShipSnapshot(SnapshotVector appliedThrust) implements SnapshotComponent {
}
