package com.angellight.spacegame.snapshot;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Relative observations from one selected frame and one publication; an absent reference denotes the stationary universe.
 *
 * @param reference frozen inspection reference, empty for the universe frame
 * @param position position relative to the selected frame, in meters
 * @param velocity velocity relative to the selected moving and rotating frame, in m/s
 * @param acceleration acceleration relative to the selected frame, in m/s²
 * @param surfaceSeparation signed geometric clearance in meters, if provided
 * @param orbit two-body prediction for the selected pair, empty when it cannot be computed
 */
public record InspectionSnapshot(Optional<BodyReference> reference, SnapshotVector position, SnapshotVector velocity, SnapshotVector acceleration, OptionalDouble surfaceSeparation, Optional<OrbitSnapshot> orbit) implements SnapshotComponent {
    /**
     * Names the coordinate frame used by this observation.
     *
     * @return selected reference's display name, or {@code "Universe"} for inertial inspection
     */
    public String referenceName() {
        return reference.isPresent() ? reference.get().identity().name() : "Universe";
    }
}
