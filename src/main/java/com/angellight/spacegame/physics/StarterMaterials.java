package com.angellight.spacegame.physics;

import com.angellight.spacegame.world.CelestialBody;

/** Editable prototype contact settings for newly generated bodies, in SI units. */
public final class StarterMaterials {
    public static final CollisionMaterial SPACECRAFT = new CollisionMaterial(10_000, 50, 0.1, true, 0.2);
    public static final double CELESTIAL_STIFFNESS = 100_000_000;
    public static final double CELESTIAL_DAMPING = 10_000;
    public static final double MAX_RADIUS_FRACTION = 0.01;
    public static final double MAX_CELESTIAL_COMPRESSION = 0.002;
    public static final double PLANET_ROTATION_PERIOD_SECONDS = 86_400;

    private StarterMaterials() { }

    /** Applies the appropriate starter material to a newly generated celestial surface. */
    public static void configure(CelestialBody body) {
        StructuralMaterials.configureCelestial(body);
        Collider collider = body.physicalBody.getCollider();
        if (collider == null) {
            return;
        }
        collider.setFriction(0.6, 0.4);
        if (body.getKind() == CelestialBody.Kind.STAR) {
            collider.setMaterial(CollisionMaterial.RIGID);
        }
        else {
            collider.setMaterial(new CollisionMaterial(CELESTIAL_STIFFNESS, CELESTIAL_DAMPING, Math.min(collider.getRadius() * MAX_RADIUS_FRACTION, MAX_CELESTIAL_COMPRESSION), false, 0.2));
        }
    }

    /** Gives celestial bodies disk inertia and starts planets and moons with one-day angular momentum. */
    public static void configureRotation(CelestialBody body) {
        double radius = body.getRadius();
        body.physicalBody.setMomentOfInertia(0.5 * body.physicalBody.getMass() * radius * radius);
        if (body.getKind() == CelestialBody.Kind.PLANET || body.getKind() == CelestialBody.Kind.MOON) {
            body.physicalBody.setAngularVelocity(2 * Math.PI / PLANET_ROTATION_PERIOD_SECONDS);
        }
    }

    /** Applies the starter material to a newly created spacecraft surface. */
    public static void configureSpacecraft(Collider collider) {
        collider.setFriction(0.6, 0.4);
        collider.setMaterial(SPACECRAFT);
    }
}
