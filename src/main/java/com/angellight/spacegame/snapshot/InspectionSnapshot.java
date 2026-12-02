package com.angellight.spacegame.snapshot;

import java.util.Optional;
import java.util.OptionalDouble;

/** Relative observations from one selected frame and one publication; an absent reference denotes the stationary universe. */
public record InspectionSnapshot(Optional<BodyReference> reference, SnapshotVector position, SnapshotVector velocity, SnapshotVector acceleration, OptionalDouble surfaceSeparation, Optional<OrbitSnapshot> orbit) implements SnapshotComponent {
    public String referenceName() {
        return reference.isPresent() ? reference.get().identity().name() : "Universe";
    }
}
