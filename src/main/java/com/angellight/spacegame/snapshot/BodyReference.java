package com.angellight.spacegame.snapshot;

import java.util.Optional;

/** A reference's frozen state, its conservative surface radius and optional exact collider shape. */
public record BodyReference(EntityIdentity identity, PhysicsSnapshot physics, double surfaceRadius, Optional<ColliderGeometrySnapshot> colliderGeometry) {
    public BodyReference(EntityIdentity identity, PhysicsSnapshot physics, double surfaceRadius) {
        this(identity, physics, surfaceRadius, Optional.empty());
    }

    /** Builds a reference from an entity's frozen physical and optional collider information. */
    public static BodyReference from(EntitySnapshot entity) {
        double radius = 0;
        if (entity.component(CelestialSnapshot.class).isPresent()) {
            radius = entity.component(CelestialSnapshot.class).get().radius();
        }
        return new BodyReference(entity.identity(), entity.physics(), entity.physics().collisionRadius().orElse(radius), entity.component(ColliderGeometrySnapshot.class));
    }
}
