package com.angellight.spacegame.snapshot;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.List;
import java.util.OptionalDouble;

/**
 * Immutable rigid-contact observations from one authoritative publication, in SI units.
 *
 * @param boundingRadius broad-phase radius in meters enclosing the collider
 * @param kineticEnergy kinetic energy in joules when the publisher supplies it
 * @param contacts copied list of contact normals, locations and reaction forces relative to this body
 */
public record CollisionSnapshot(double boundingRadius, OptionalDouble kineticEnergy, List<Contact> contacts) implements SnapshotComponent {
    /**
     * Freezes one body's collision diagnostics and defensively copies the contact list.
     *
     * @param boundingRadius broad-phase radius in meters enclosing the collider
     * @param kineticEnergy kinetic energy in joules when the publisher supplies it
     * @param contacts copied list of contact normals, locations and reaction forces relative to this body
     */
    public CollisionSnapshot {
        contacts = List.copyOf(contacts);
    }

    /**
     * Current contact point, outward normal and solved support force for one physical neighbor.
     *
     * @param otherBodyId persistent physical-body ID of the other collider
     * @param pointOffset contact point relative to the observed body's center, expressed in universe axes and
     *     meters
     * @param normal unit normal expressed in universe axes for this contact
     * @param force reaction force applied to the observed body in newtons, in universe axes
     */
    public record Contact(long otherBodyId, SnapshotVector pointOffset, SnapshotVector normal, SnapshotVector force) { }
}
