package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.physics.MaterialFailure;

/** Immutable circle and contact diagnostics from one authoritative publication, in SI units. */
public record CollisionSnapshot(double trueRadius, double maximumCompression, boolean failed, OptionalDouble kineticEnergy, OptionalDouble elasticEnergy, List<Contact> contacts, Optional<MaterialFailure> failure, Optional<RigidTransfer> lastRigidTransfer) implements SnapshotComponent {
    public CollisionSnapshot {
        contacts = List.copyOf(contacts);
    }

    /**
     * Point offset and outward unit normal use universe-aligned axes. Active contacts describe
     * final geometry; ended contacts retain the last measured point offset and normal.
     * Force is from the last force pass. Impulse and pair energy losses sum the outer update.
     * Both bodies report the same pair losses, while force and impulse have opposite signs.
     * The damping-loss field also includes dissipated unloading and fracture energy.
     */
    public record Contact(long otherBodyId, boolean active, SnapshotVector pointOffset, SnapshotVector normal, double compression, double otherCompression, SnapshotVector force, SnapshotVector rigidImpulse, OptionalDouble dampingLoss, OptionalDouble frictionLoss, OptionalDouble rigidNormalLoss) { }

    /** Most recent single rigid impulse on this body, retained for diagnostic readers between publications. */
    public record RigidTransfer(long otherBodyId, SnapshotVector impulse, OptionalDouble normalLoss, OptionalDouble frictionLoss) { }
}
