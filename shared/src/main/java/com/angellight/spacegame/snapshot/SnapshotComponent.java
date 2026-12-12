package com.angellight.spacegame.snapshot;

/**
 * An immutable observable entity component. Implementations must contain only
 * immutable values or defensive copies, never live entities or mutable state.
 * New fluid, fuel, thermal or construction snapshots can implement this contract
 * without expanding EntitySnapshot's fields.
 */
public interface SnapshotComponent {
}
