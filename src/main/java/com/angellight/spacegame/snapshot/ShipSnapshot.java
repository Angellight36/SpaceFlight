package com.angellight.spacegame.snapshot;

/** Ship-specific observable state, including server-known actuator limits used for advisory navigation estimates. */
public record ShipSnapshot(SnapshotVector appliedThrust, boolean wreck, double maximumThrust, double maximumTorque) implements SnapshotComponent {
    public ShipSnapshot(SnapshotVector appliedThrust, boolean wreck) { this(appliedThrust, wreck, 0, 0); }
    public ShipSnapshot(SnapshotVector appliedThrust) { this(appliedThrust, false, 0, 0); }

    public ShipSnapshot {
        if (!Double.isFinite(maximumThrust) || maximumThrust < 0 || !Double.isFinite(maximumTorque) || maximumTorque < 0) {
            throw new IllegalArgumentException("Ship actuator limits must be finite and nonnegative");
        }
    }
}
