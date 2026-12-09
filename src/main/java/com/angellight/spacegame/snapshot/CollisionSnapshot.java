package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.OptionalDouble;

/** Immutable rigid-contact observations from one authoritative publication, in SI units. */
public record CollisionSnapshot(double boundingRadius, OptionalDouble kineticEnergy, List<Contact> contacts) implements SnapshotComponent {
    public CollisionSnapshot {
        contacts = List.copyOf(contacts);
    }

    /** Current contact point, outward normal and solved support force for one physical neighbor. */
    public record Contact(long otherBodyId, SnapshotVector pointOffset, SnapshotVector normal, SnapshotVector force) { }
}
