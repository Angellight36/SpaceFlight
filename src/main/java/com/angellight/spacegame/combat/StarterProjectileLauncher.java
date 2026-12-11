package com.angellight.spacegame.combat;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.MotionTrajectory;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.RigidCollisionDetector;
import com.angellight.spacegame.ship.SpaceShip;

/** Server-side fixed-mount starter weapon; ammunition storage and energy are not simulated yet. */
public final class StarterProjectileLauncher {
    /** Inertial mass of a starter round in kilograms. */
    public static final double PROJECTILE_MASS_KILOGRAMS = 0.05;
    /** Radius of a starter round's circular collider, in meters. */
    public static final double PROJECTILE_RADIUS_METERS = 0.03;
    /** Launch speed in m/s relative to the moving muzzle. */
    public static final double MUZZLE_SPEED_METERS_PER_SECOND = 300;
    /** Lateral offset of the launcher mount in the starter ship's local frame, in meters. */
    public static final double MOUNT_HEIGHT_METERS = 0.15;
    /** Maximum active age of a starter round in simulated seconds. */
    public static final double LIFETIME_SECONDS = 30;
    /** Maximum number of simultaneous active rounds in a game state. */
    public static final int MAX_ACTIVE_PROJECTILES = 64;
    /** Minimum simulated seconds between shots accepted by the server for one player. */
    public static final double MINIMUM_GAME_TIME_BETWEEN_SHOTS = 0.25;
    private static final double MUZZLE_CLEARANCE_METERS = 0.01;

    private StarterProjectileLauncher() { }

    /**
     * Creates a projectile only if its muzzle is clear, then applies its equal-and-opposite recoil.
     *
     * @param state authoritative state in which to check the muzzle and register the projectile
     * @param ship operational spacecraft supplying the muzzle pose and receiving recoil
     * @return newly registered projectile with its initial inertial velocity
     * @throws IllegalStateException if the ship is a wreck, the projectile limit is reached, or the muzzle is
     *     obstructed
     */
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

        PhysicalBody probe = muzzleProbe(launchPosition);
        MuzzleObstruction obstruction = muzzleObstruction(state, probe);
        if (obstruction != null) {
            throw new IllegalStateException("Projectile muzzle overlaps physical body #" + obstruction.body().getID() + " by " + obstruction.penetrationMeters() + " m");
        }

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

    /** Builds the exact circular projectile volume for a read-only muzzle clearance query. */
    private static PhysicalBody muzzleProbe(Vec2 launchPosition) {
        IDGenerator probeIdentification = new IDGenerator();
        PhysicalBody probe = new PhysicalBody(probeIdentification, PROJECTILE_MASS_KILOGRAMS);
        probe.setCollider(new Collider(new Circle(PROJECTILE_RADIUS_METERS)));
        probe.setMassGeometry(new Circle(PROJECTILE_RADIUS_METERS));
        probe.setPosition(launchPosition);
        return probe;
    }

    /** Finds the first currently overlapping collider along the proposed launch origin. */
    private static MuzzleObstruction muzzleObstruction(GameState state, PhysicalBody probe) {
        RigidCollisionDetector detector = new RigidCollisionDetector();
        MotionTrajectory probeTrajectory = MotionTrajectory.capture(probe);
        for (PhysicalBody body : state.physics.bodies) {
            if (body.getCollider() == null) {
                continue;
            }
            if (isActiveProjectile(state, body)) {
                continue;
            }
            var contact = detector.query(probe, probeTrajectory, body, MotionTrajectory.capture(body), 0);
            if (contact.isPresent() && contact.orElseThrow().kind() == RigidCollisionDetector.Kind.OVERLAPPING) {
                return new MuzzleObstruction(body, -contact.orElseThrow().separation());
            }
        }
        return null;
    }

    /** Allows multiple launched rounds to share the weapon's instantaneous muzzle volume. */
    private static boolean isActiveProjectile(GameState state, PhysicalBody body) {
        for (Projectile projectile : state.projectiles) {
            if (projectile.getPhysicalBody() == body) {
                return true;
            }
        }
        return false;
    }

    /** Names the first overlapping rigid body and the penetration depth at the proposed muzzle. */
    private record MuzzleObstruction(PhysicalBody body, double penetrationMeters) { }
}
