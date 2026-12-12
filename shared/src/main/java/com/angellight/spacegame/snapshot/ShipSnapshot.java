package com.angellight.spacegame.snapshot;

/**
 * Ship-specific observable state, including server-known actuator limits used for advisory navigation estimates.
 *
 * @param appliedThrust applied thrust in universe axes, in newtons
 * @param wreck whether the ship has failed and is no longer operational
 * @param maximumThrust available forward thrust in newtons
 * @param maximumTorque available steering torque in N·m
 */
public record ShipSnapshot(SnapshotVector appliedThrust, boolean wreck, double maximumThrust, double maximumTorque) implements SnapshotComponent {
    /**
     * Captures thrust and failure state with unspecified control limits represented by zero.
     *
     * @param appliedThrust applied thrust in universe axes, in newtons
     * @param wreck whether the ship has failed and is no longer operational
     * @throws IllegalArgumentException if a supplied control limit is negative or nonfinite
     */
    public ShipSnapshot(SnapshotVector appliedThrust, boolean wreck) { this(appliedThrust, wreck, 0, 0); }
    /**
     * Captures thrust for an operational ship with unspecified control limits.
     *
     * @param appliedThrust applied thrust in universe axes, in newtons
     * @throws IllegalArgumentException if a supplied control limit is negative or nonfinite
     */
    public ShipSnapshot(SnapshotVector appliedThrust) { this(appliedThrust, false, 0, 0); }

    /**
     * Captures spacecraft thrust, control limits and operational state.
     *
     * @param appliedThrust applied thrust in universe axes, in newtons
     * @param wreck whether the ship has failed and is no longer operational
     * @param maximumThrust available forward thrust in newtons
     * @param maximumTorque available steering torque in N·m
     * @throws IllegalArgumentException if a supplied control limit is negative or nonfinite
     */
    public ShipSnapshot {
        if (!Double.isFinite(maximumThrust) || maximumThrust < 0 || !Double.isFinite(maximumTorque) || maximumTorque < 0) {
            throw new IllegalArgumentException("Ship actuator limits must be finite and nonnegative");
        }
    }
}
