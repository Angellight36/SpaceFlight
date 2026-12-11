package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.spacegame.world.CelestialBody;

/** Editable prototype contact settings for newly generated bodies, in SI units. */
public final class StarterMaterials {
    private static final double SPACECRAFT_RESTITUTION = 0.2;
    private static final double CELESTIAL_RESTITUTION = 0.2;
    /** Default planet rotation period in simulated seconds. */
    public static final double PLANET_ROTATION_PERIOD_SECONDS = 86_400;

    private StarterMaterials() { }

    /**
     * Applies the appropriate starter material to a newly generated celestial surface.
     *
     * @param body physical body whose current state is read
     */
    public static void configure(CelestialBody body) {
        StructuralMaterials.configureCelestial(body);
        Collider collider = body.physicalBody.getCollider();
        if (collider == null) {
            return;
        }
        collider.setFriction(0.6, 0.4);
        if (body.getKind() == CelestialBody.Kind.STAR) {
            collider.setRestitution(0);
        }
        else {
            collider.setRestitution(CELESTIAL_RESTITUTION);
        }
    }

    /**
     * Gives celestial bodies disk inertia and starts planets and moons with one-day angular momentum.
     *
     * @param body physical body whose current state is read
     */
    public static void configureRotation(CelestialBody body) {
        double radius = body.getRadius();
        body.physicalBody.setMomentOfInertia(0.5 * body.physicalBody.getMass() * radius * radius);
        if (body.getKind() == CelestialBody.Kind.PLANET || body.getKind() == CelestialBody.Kind.MOON) {
            body.physicalBody.setAngularVelocity(2 * Math.PI / PLANET_ROTATION_PERIOD_SECONDS);
        }
    }

    /**
     * Applies the starter material to a newly created spacecraft surface.
     *
     * @param collider starter spacecraft collision proxy to configure
     */
    public static void configureSpacecraft(Collider collider) {
        collider.setFriction(0.6, 0.4);
        collider.setRestitution(SPACECRAFT_RESTITUTION);
    }
}
