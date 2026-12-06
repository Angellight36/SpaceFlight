package com.angellight.spacegame.combat;

import java.util.Objects;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShip;

/** Server-side fixed-mount starter weapon; ammunition storage and energy are not simulated yet. */
public final class StarterProjectileLauncher {
    public static final double PROJECTILE_MASS_KILOGRAMS = 0.05;
    public static final double PROJECTILE_RADIUS_METERS = 0.03;
    public static final double MUZZLE_SPEED_METERS_PER_SECOND = 300;
    public static final double MOUNT_HEIGHT_METERS = 0.15;
    public static final double LIFETIME_SECONDS = 30;
    public static final int MAX_ACTIVE_PROJECTILES = 64;
    public static final double MINIMUM_GAME_TIME_BETWEEN_SHOTS = 0.25;
    private static final double MUZZLE_CLEARANCE_METERS = 0.01;

    private StarterProjectileLauncher() { }

    /** Creates a body just outside the ship's true forward support, applies its muzzle impulse and equal recoil. */
    public static Projectile fire(GameState state, SpaceShip ship) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(ship, "ship");
        if (ship.isWreck()) {
            throw new IllegalStateException("A wreck cannot fire");
        }
        if (state.projectileCount() >= MAX_ACTIVE_PROJECTILES) {
            throw new IllegalStateException("Projectile capacity reached");
        }
        var directionAngle = ship.physicalBody.getHeading();
        Vec2 direction = directionAngle.rotate(new Vec2(1, 0));
        Vec2 localMount = new Vec2(ship.physicalBody.getCollider().getGeometry().support(1, 0) + PROJECTILE_RADIUS_METERS + MUZZLE_CLEARANCE_METERS, MOUNT_HEIGHT_METERS);
        Vec2 mount = directionAngle.rotate(localMount);
        Vec2 shipPosition = ship.physicalBody.getPosition();
        Vec2 launchPosition = new Vec2(shipPosition.x + mount.x, shipPosition.y + mount.y);
        Vec2 shipVelocity = ship.physicalBody.getVelocity();
        double angularVelocity = ship.physicalBody.getAngularVelocity();
        Vec2 inheritedPointVelocity = new Vec2(shipVelocity.x - angularVelocity * mount.y, shipVelocity.y + angularVelocity * mount.x);
        Vec2 muzzleVelocity = new Vec2(direction.x * MUZZLE_SPEED_METERS_PER_SECOND, direction.y * MUZZLE_SPEED_METERS_PER_SECOND);

        Projectile projectile = new Projectile(state.identification, state.physics, PROJECTILE_MASS_KILOGRAMS, PROJECTILE_RADIUS_METERS);
        projectile.getPhysicalBody().setPosition(launchPosition);
        projectile.getPhysicalBody().setHeading(directionAngle);
        projectile.getPhysicalBody().setVelocity(inheritedPointVelocity.x + muzzleVelocity.x, inheritedPointVelocity.y + muzzleVelocity.y);

        // The simulated round is newly created rather than removed from an onboard magazine. This opposite muzzle impulse models only the relative ejection momentum.
        Vec2 recoil = new Vec2(-PROJECTILE_MASS_KILOGRAMS * muzzleVelocity.x, -PROJECTILE_MASS_KILOGRAMS * muzzleVelocity.y);
        ship.physicalBody.applyImpulse(recoil, mount);
        state.registerProjectile(projectile);
        return projectile;
    }
}
