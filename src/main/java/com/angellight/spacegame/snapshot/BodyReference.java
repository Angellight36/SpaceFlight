package com.angellight.spacegame.snapshot;

import java.util.Optional;

/**
 * A reference's frozen state, its conservative surface radius and optional exact collider shape.
 *
 * @param identity persistent entity identity and display name
 * @param physics frozen physical state in inertial universe coordinates
 * @param surfaceRadius reference surface or bounding radius in meters, or zero when unavailable
 * @param colliderGeometry immutable collider shape and local center of mass, if available for exact separation
 */
public record BodyReference(EntityIdentity identity, PhysicsSnapshot physics, double surfaceRadius, Optional<ColliderGeometrySnapshot> colliderGeometry) {
    /**
     * Creates a reference with only a bounding surface radius for separation estimates.
     *
     * @param identity persistent entity identity and display name
     * @param physics frozen physical state in inertial universe coordinates
     * @param surfaceRadius reference surface or bounding radius in meters, or zero when unavailable
     */
    public BodyReference(EntityIdentity identity, PhysicsSnapshot physics, double surfaceRadius) {
        this(identity, physics, surfaceRadius, Optional.empty());
    }

    /**
     * Builds a reference from an entity's frozen physical and optional collider information.
     *
     * @param entity frozen publication entry supplying identity and observable components
     * @return reference containing the physics, radius and optional collider geometry
     */
    public static BodyReference from(EntitySnapshot entity) {
        double radius = 0;
        if (entity.component(CelestialSnapshot.class).isPresent()) {
            radius = entity.component(CelestialSnapshot.class).get().radius();
        }
        return new BodyReference(entity.identity(), entity.physics(), entity.physics().collisionRadius().orElse(radius), entity.component(ColliderGeometrySnapshot.class));
    }
}
