package com.angellight.spacegame.snapshot;

/** Frozen physical state and geometric surface radius for one published celestial body. */
public record BodyReference(EntityIdentity identity, PhysicsSnapshot physics, double surfaceRadius) {
    /**
     * Builds a reference from an entity's frozen physical and celestial components.
     *
     * @param entity frozen publication entry supplying identity and observable components
     * @return reference with its geometric surface radius, or zero when the entity has none
     */
    public static BodyReference from(EntitySnapshot entity) {
        double radius = entity.component(CelestialSnapshot.class).map(CelestialSnapshot::radius).orElse(0d);
        if (radius == 0 && entity.physics().surfaceRadius().isPresent()) {
            radius = entity.physics().surfaceRadius().getAsDouble();
        }
        return new BodyReference(entity.identity(), entity.physics(), radius);
    }
}
