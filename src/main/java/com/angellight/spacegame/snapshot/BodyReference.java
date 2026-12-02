package com.angellight.spacegame.snapshot;

/** A physical reference's frozen state and surface radius (zero if unknown), from the inspected entity's update. */
public record BodyReference(EntityIdentity identity, PhysicsSnapshot physics, double surfaceRadius) {
    public static BodyReference from(EntitySnapshot entity) {
        double radius = 0;
        if (entity.component(CelestialSnapshot.class).isPresent()) radius = entity.component(CelestialSnapshot.class).get().radius();
        return new BodyReference(entity.identity(), entity.physics(), entity.physics().collisionRadius().orElse(radius));
    }
}
