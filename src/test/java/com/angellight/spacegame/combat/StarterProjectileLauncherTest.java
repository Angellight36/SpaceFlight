package com.angellight.spacegame.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSerialization;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.CollisionMaterial;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.physics.StructuralMaterial;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.SimulationEnvironment;

class StarterProjectileLauncherTest {
    @Test
    void launchUsesRotatedMountPointVelocityAndEqualOppositeRecoilImpulse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = new SpaceShip(state.identification, state.physics);
        state.registerSpacecraft(ship);
        ship.physicalBody.setPosition(100, -50);
        ship.physicalBody.setVelocity(3, -4);
        Angle2D heading = new Angle2D();
        heading.setAngle(Math.PI / 2);
        ship.physicalBody.setHeading(heading);
        ship.physicalBody.setAngularVelocity(2);
        double initialAngularVelocity = ship.physicalBody.getAngularVelocity();
        double inertia = ship.physicalBody.getMomentOfInertia();

        Projectile projectile = StarterProjectileLauncher.fire(state, ship);
        Vec2 mount = new Vec2(-StarterProjectileLauncher.MOUNT_HEIGHT_METERS, SpaceShip.STARTER_GEOMETRY.support(1, 0) + StarterProjectileLauncher.PROJECTILE_RADIUS_METERS + 0.01);
        Vec2 position = projectile.getPhysicalBody().getPosition();
        Vec2 velocity = projectile.getPhysicalBody().getVelocity();
        assertEquals(100 + mount.x, position.x, 1e-12);
        assertEquals(-50 + mount.y, position.y, 1e-12);
        assertEquals(3 - 2 * mount.y, velocity.x, 1e-12);
        assertEquals(-4 + 2 * mount.x + StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND, velocity.y, 1e-12);
        assertEquals(3, ship.physicalBody.getVelocity().x, 1e-12);
        assertEquals(-4 - StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND, ship.physicalBody.getVelocity().y, 1e-12);
        assertEquals(initialAngularVelocity + mount.x * -StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND / inertia, ship.physicalBody.getAngularVelocity(), 1e-12);
        assertEquals(1, state.projectileCount());
        assertTrue(ship.physicalBody.getCollider().containsEffective(0, 0));
        assertNotEquals(ship.getID(), projectile.getID());
    }

    @Test
    void projectileIdentityAndAgeSurviveStateRoundTripAndSnapshotPresentationData() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        Projectile projectile = StarterProjectileLauncher.fire(state, state.getFirstPlayer().spacecraft());
        projectile.advanceAge(4.25);
        SerializationBuffer data = new SerializationBuffer();
        data.put("State", state);
        GameState restored = GameSerialization.createRegistry().bind(SerializationParser.parse(data.toString())).get("State").asObject(GameState.class);
        Projectile saved = restored.projectiles.iterator().next();
        assertEquals(projectile.getID(), saved.getID());
        assertEquals(projectile.getPhysicalBody().getID(), saved.getPhysicalBody().getID());
        assertEquals(4.25, saved.getAgeSeconds());
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.publish(restored, Map.of(), new SnapshotContext(1, 0, 1, "empty-space"));
        EntitySnapshot observation = snapshots.snapshots().stream().filter(new ProjectileIdentity(projectile.getID())).findFirst().orElseThrow();
        assertEquals("PROJECTILE #" + projectile.getID(), observation.identity().name());
        assertTrue(observation.component(com.angellight.spacegame.snapshot.VisualSnapshot.class).isPresent());
    }

    @Test
    void simulatedLifetimeExpiresRoundAndUnregistersItsPhysicalBody() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        Projectile projectile = StarterProjectileLauncher.fire(state, state.getFirstPlayer().spacecraft());
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(StarterProjectileLauncher.LIFETIME_SECONDS + 0.01, 1, Map.of());
        assertEquals(0, state.projectileCount());
        assertFalse(hasBody(state, projectile.getPhysicalBody()));
    }

    @Test
    void highSpeedProjectileImpactUsesMaterialFailureAndPreservesLinearMomentum() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip shooter = state.getFirstPlayer().spacecraft();
        shooter.physicalBody.setPosition(-10, 0);
        shooter.physicalBody.setVelocity(0, 0);
        shooter.physicalBody.setHeading(new Angle2D(0));
        SpaceShip target = new SpaceShip(state.identification, state.physics);
        state.registerSpacecraft(target);
        target.physicalBody.setPosition(0, 0);
        target.physicalBody.setVelocity(0, 0);
        target.physicalBody.setHeading(new Angle2D(0));

        Projectile projectile = StarterProjectileLauncher.fire(state, shooter);
        Vec2 momentumAfterLaunch = totalMomentum(state);
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(0.04, 100, Map.of());

        assertTrue(target.isWreck(), "A high-speed round should fail the starter spacecraft through its collision material; target velocity=" + target.physicalBody.getVelocity() + " projectile position=" + projectile.getPhysicalBody().getPosition() + " work=" + simulation.collisionWork());
        assertFalse(target.physicalBody.getCollider().isFailed(), "Interim wreckage remains physically collidable");
        assertTrue(target.physicalBody.getCollider().getMaterial().breakable(), "Structural failure preserves the rigid solver's collision material");
        Vec2 momentumAfterImpact = totalMomentum(state);
        assertEquals(momentumAfterLaunch.x, momentumAfterImpact.x, 1e-6);
        assertEquals(momentumAfterLaunch.y, momentumAfterImpact.y, 1e-6);
        assertTrue(simulation.collisionWork().forceEvaluations() < 100_000, simulation.collisionWork().toString());
    }

    @Test
    void projectileFailureAtFirstImpactRemovesItBeforeLaterSameSubdivisionTargets() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip shooter = state.getFirstPlayer().spacecraft();
        shooter.physicalBody.setPosition(-10, 0);
        shooter.physicalBody.setVelocity(0, 0);
        shooter.physicalBody.setHeading(new Angle2D(0));
        Projectile projectile = StarterProjectileLauncher.fire(state, shooter);
        projectile.getPhysicalBody().setStructuralIntegrity(new StructuralIntegrity(new StructuralMaterial(7800, 1_000, 10_000, 100, 1_000, 1e12, 1e15, 1e15, 1, 0.004, 0.02), 10));

        PhysicalBody firstTarget = stationaryTarget(state, -5, 1000);
        PhysicalBody laterTarget = stationaryTarget(state, -1, 1);
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(0.5, 1, Map.of());

        assertEquals(0, state.projectileCount());
        assertTrue(projectile.getPhysicalBody().getStructuralIntegrity().failed());
        assertTrue(firstTarget.getVelocity().x > 0);
        assertEquals(0, laterTarget.getVelocity().x, 1e-6);
        assertEquals(1, simulation.rigidCollisionAdvance().impactsApplied());
    }

    @Test
    void launcherStopsAtItsGlobalActiveProjectileLimit() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        for (int index = 0; index < StarterProjectileLauncher.MAX_ACTIVE_PROJECTILES; index++) StarterProjectileLauncher.fire(state, ship);
        assertEquals(StarterProjectileLauncher.MAX_ACTIVE_PROJECTILES, state.projectileCount());
        assertThrows(IllegalStateException.class, new ProjectileCapacityAttempt(state, ship));
    }

    private static Vec2 totalMomentum(GameState state) {
        Vec2 momentum = new Vec2(0, 0);
        for (var body : state.physics.bodies) {
            Vec2 velocity = body.getVelocity();
            momentum.x += body.getMass() * velocity.x;
            momentum.y += body.getMass() * velocity.y;
        }
        return momentum;
    }

    private static PhysicalBody stationaryTarget(GameState state, double x, double mass) {
        PhysicalBody target = new PhysicalBody(state.identification, mass);
        target.setCollider(new Collider(new Circle(0.5)));
        target.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 0));
        target.setPosition(x, 0);
        state.physics.bodies.add(target);
        return target;
    }

    private static boolean hasBody(GameState state, com.angellight.spacegame.physics.PhysicalBody expected) {
        for (var body : state.physics.bodies) if (body == expected) {
            return true;
        }
        return false;
    }

    private record ProjectileIdentity(long id) implements java.util.function.Predicate<EntitySnapshot> {
        @Override public boolean test(EntitySnapshot snapshot) { return snapshot.identity().id() == id; }
    }

    private record ProjectileCapacityAttempt(GameState state, SpaceShip ship) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { StarterProjectileLauncher.fire(state, ship); }
    }
}
