package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.spacegame.world.CelestialBody;

/**
 * Provisional SI mechanical materials and integrity capacities for the starter simulation.
 * Densities are descriptive until constructed component volumes determine mass. Starter values
 * intentionally treat a direct 300 m/s projectile hit as destructive, while ordinary 5 N thrust
 * and resting contact remain below yield. The damage resistances and effective areas are gameplay
 * estimates; they are not a calibrated alloy database or measured peak-stress model.
 */
public final class StructuralMaterials {
    /** Light alloy prototype with 0.02 m² body area, 4 ms impact duration and 100 raw integrity points. */
    public static final StructuralMaterial STARTER_SPACECRAFT = new StructuralMaterial(2700, 250_000, 3_000_000, 20_000, 50_000_000, 10_000, 100_000, 10_000, 10, 0.004, 0.02);
    /** Full raw integrity of a newly created starter spacecraft hull. */
    public static final double STARTER_SPACECRAFT_MAX_INTEGRITY = 100;
    /** Dense projectile casing with a circular frontal area and short hypothetical impact duration. */
    public static final StructuralMaterial STARTER_PROJECTILE = new StructuralMaterial(7800, 1_500_000, 1_000_000_000, 20_000, 100_000_000, 100_000, 1_000_000, 100_000, 1, 0.0005, Math.PI * 0.03 * 0.03);
    /** Full raw integrity of a newly launched starter projectile. */
    public static final double STARTER_PROJECTILE_MAX_INTEGRITY = 10;
    /** Strong non-fragmenting rocky preset; its large area keeps routine spacecraft impacts harmless to terrain. */
    public static final StructuralMaterial PLANETARY_ROCK = new StructuralMaterial(3000, 100_000_000, 1_000_000_000, 10_000_000, 100_000_000_000.0, 1_000_000, 1_000_000_000, 10_000_000, 60, 0.01, 1_000_000);
    /** Full raw integrity of a new rocky celestial body. */
    public static final double PLANETARY_ROCK_MAX_INTEGRITY = 1_000_000_000_000.0;

    private StructuralMaterials() { }

    /**
     * Attaches the single-component starter spacecraft material without deriving mass from density.
     *
     * @param body physical body whose current state is read
     */
    public static void configureSpacecraft(PhysicalBody body) {
        configure(body, STARTER_SPACECRAFT, STARTER_SPACECRAFT_MAX_INTEGRITY);
    }

    /**
     * Attaches provisional casing properties to a starter projectile.
     *
     * @param body physical body whose current state is read
     */
    public static void configureProjectile(PhysicalBody body) {
        configure(body, STARTER_PROJECTILE, STARTER_PROJECTILE_MAX_INTEGRITY);
    }

    /**
     * Gives rocky planets, moons, and asteroids non-fragmenting structural state.
     *
     * @param body physical body whose current state is read
     */
    public static void configureCelestial(CelestialBody body) {
        if (body.getKind() != CelestialBody.Kind.STAR) {
            configure(body.physicalBody, PLANETARY_ROCK, PLANETARY_ROCK_MAX_INTEGRITY);
        }
    }

    private static void configure(PhysicalBody body, StructuralMaterial material, double maxIntegrity) {
        if (body.getStructuralIntegrity() == null) {
            body.setStructuralIntegrity(new StructuralIntegrity(material, maxIntegrity));
        }
    }
}
