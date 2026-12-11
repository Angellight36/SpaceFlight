package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.combat.StarterProjectileLauncher;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.FlightController;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Reproduces surface torque budgets and blocked-muzzle contacts from authoritative gameplay state. */
class RigidContactIncidentTest {
    private static final double STEP_SECONDS = 1d / 240;

    @Test
    void forwardThrustIntoSurfaceCanOutweighThrusterTorqueWithFiniteContactBudget() {
        SurfaceScene scene = facingIntoPlanet();
        GameSimulation simulation = new GameSimulation(scene.state());
        simulation.enableCollisionDiagnostics();
        SpaceShipIntent intent = new SpaceShipIntent(1, 0, scene.planet().getAngularVelocity());
        FlightController controller = new FlightController(scene.ship().getFlightControllerConfiguration());
        double requestedTorque = controller.requestTorque(scene.ship().physicalBody, intent);
        simulation.step(STEP_SECONDS, Map.of(1L, intent));
        CollisionSnapshot.Contact measuredContact = surfaceContact(simulation, scene);
        double firstAppliedTorque = thrusterTorque(scene.ship());

        for (int tick = 1; tick < 24; tick++) {
            simulation.step(STEP_SECONDS, Map.of(1L, intent));
        }

        double appliedTorque = thrusterTorque(scene.ship());
        double finalRequestedTorque = controller.requestTorque(scene.ship().physicalBody, intent);
        double torqueCapacity = directionalTorqueCapacity(scene.ship());
        CollisionSnapshot.Contact contact = measuredContact;
        double normalForce = contactForce(contact, scene.radialX(), scene.radialY());
        double tangentialForce = contactForce(contact, -scene.radialY(), scene.radialX());
        double armX = contact.pointOffset().x();
        double armY = contact.pointOffset().y();
        double normalTorque = cross(armX, armY, scene.radialX() * normalForce, scene.radialY() * normalForce);
        double frictionTorque = cross(armX, armY, -scene.radialY() * tangentialForce, scene.radialX() * tangentialForce);
        double frictionTorqueLimit = Math.sqrt(scene.ship().physicalBody.getCollider().getStaticFriction() * scene.planet().getCollider().getStaticFriction()) * normalForce * Math.abs(armX * scene.radialX() + armY * scene.radialY());

        assertTrue(Math.abs(requestedTorque) > torqueCapacity, "The heading controller must keep requesting beyond the thruster's signed torque capacity");
        assertEquals(0.6461538461538462, Math.abs(appliedTorque), 1e-6, "The allocator's force limit reduces this full-power command below its 0.7 N m directional cap");
        assertEquals(0.6461538461538462, Math.abs(firstAppliedTorque), 1e-6);
        assertTrue(requestedTorque * firstAppliedTorque > 0, "The initial allocated moment must follow the controller's chosen shortest-turn direction");
        assertTrue(normalForce > 2.5, "Contact support must include the ship's forward thrust into the planet; N=" + normalForce + ", thrust=" + scene.ship().getThrust() + ", contact force=" + contact.force());
        assertEquals(0.887, normalTorque, 0.02, "The selected corner's normal force contributes a finite opposing moment");
        assertEquals(0.887, frictionTorqueLimit, 0.02, "The static Coulomb force bound produces a finite resisting moment at the measured lever arm");
        assertEquals(0.445, frictionTorque, 0.03);
        assertTrue(Double.isFinite(normalTorque), "The measured corner-contact normal moment must remain finite");
        assertTrue(normalTorque * firstAppliedTorque < 0, "The off-center normal reaction opposes the initial commanded rotation");
        assertTrue(frictionTorqueLimit > Math.abs(firstAppliedTorque), "Static friction's bounded moment exceeds the allocated thruster moment");
        assertTrue(Math.abs(normalTorque) + frictionTorqueLimit > Math.abs(firstAppliedTorque), "Finite normal and Coulomb reaction moments exceed the allocated thruster moment");
        assertTrue(Math.abs(frictionTorque) <= frictionTorqueLimit, "Measured tangential friction must remain within its Coulomb bound");
        assertTrue(Math.abs(tangentialForce) <= Math.sqrt(scene.ship().physicalBody.getCollider().getStaticFriction() * scene.planet().getCollider().getStaticFriction()) * normalForce,
                "Measured static friction must remain within the finite Coulomb force bound");
        assertTrue(Math.abs(scene.ship().physicalBody.getAngularVelocity() - scene.planet().getAngularVelocity()) < 0.01,
                "Contact resistance should strongly slow this saturated full-thrust turn; relative omega=" + (scene.ship().physicalBody.getAngularVelocity() - scene.planet().getAngularVelocity()));
        assertTrue(finalRequestedTorque * appliedTorque > 0, "The heading controller must keep requesting in the current shortest-turn direction");
        assertTrue(Math.abs(finalRequestedTorque) > torqueCapacity);
        assertTrue(simulation.getState().getSimulationSeconds() > 0, "The supported craft must keep advancing");
    }

    @Test
    void sufficientOutwardForceAndTorqueReleaseTheContactAndPermitRotation() {
        SurfaceScene scene = facingIntoPlanet();
        GameSimulation simulation = new GameSimulation(scene.state());
        scene.ship().physicalBody.addForce(scene.radialX() * 20, scene.radialY() * 20);
        scene.ship().physicalBody.addTorque(-2.0);

        simulation.step(0.1, Map.of());

        assertTrue(scene.ship().physicalBody.getPosition().x - scene.planet().getPosition().x > scene.planet().getCollider().getRadius() + 0.5,
                "Outward force greater than surface gravity must move the craft clear of the surface");
        assertTrue(scene.ship().physicalBody.getAngularVelocity() < scene.planet().getAngularVelocity() - 0.1,
                "External torque above the static-friction moment must rotate the spacecraft");
        var contacts = new RigidCollisionDetector().contactsAtCurrentState(scene.state().physics);
        assertTrue(contacts.isEmpty(), "The released pair must stop acting as a persistent support; position=" + scene.ship().physicalBody.getPosition() + ", omega=" + scene.ship().physicalBody.getAngularVelocity() + ", contacts=" + contacts);
        assertEquals(0.1, scene.state().getSimulationSeconds(), 1e-12);
    }

    @Test
    void aRotatingBodyCanSlipAndRotateWhileItsSurfaceContactRemainsActive() {
        SurfaceScene scene = facingIntoPlanet();
        GameSimulation simulation = new GameSimulation(scene.state());
        scene.ship().physicalBody.addTorque(-0.2);

        simulation.step(0.01, Map.of());

        assertTrue(Math.abs(scene.ship().physicalBody.getAngularVelocity() - scene.planet().getAngularVelocity()) > 1e-3,
                "Kinetic friction must permit angular motion once the finite static bound is exceeded");
        assertFalse(new RigidCollisionDetector().contactsAtCurrentState(scene.state().physics).isEmpty(),
                "The short rotation should still be supported by a live surface contact");
        assertEquals(0.01, scene.state().getSimulationSeconds(), 1e-12);
    }

    @Test
    void firingIntoAPlanetRejectsAnOverlappingMuzzleAndDoesNotBreakSimulationProgress() {
        SurfaceScene scene = facingIntoPlanet(SimulationEnvironment.SOLAR_SYSTEM);
        GameSimulation simulation = new GameSimulation(scene.state());
        Vec2 velocityBefore = scene.ship().physicalBody.getVelocity();
        double angularVelocityBefore = scene.ship().physicalBody.getAngularVelocity();

        IllegalStateException blocked = assertThrows(IllegalStateException.class, new ProjectileFireAction(scene));

        assertTrue(blocked.getMessage().contains(Long.toString(scene.planet().getID())), "The obstructing physical body should be named in the fire rejection");
        assertTrue(blocked.getMessage().contains("by "), "The rejection should include measured muzzle penetration");
        assertEquals(6, scene.planet().getID(), "The reproduction maps reported body 6 to the planet collider");
        assertEquals(0, scene.state().projectileCount(), "A round without a nonoverlapping muzzle position must not enter the physics registry");
        assertEquals(13, scene.state().identification.getCurrentCount(), "Rejecting the obstructed round must not allocate the reported projectile body 14");
        assertEquals(velocityBefore.x, scene.ship().physicalBody.getVelocity().x, 0, "Rejected fire must not apply recoil");
        assertEquals(velocityBefore.y, scene.ship().physicalBody.getVelocity().y, 0, "Rejected fire must not apply recoil");
        assertEquals(angularVelocityBefore, scene.ship().physicalBody.getAngularVelocity(), 0);

        simulation.step(STEP_SECONDS, Map.of());

        assertEquals(STEP_SECONDS, scene.state().getSimulationSeconds(), 1e-12, "A blocked shot must leave the next authoritative tick able to advance");
        assertTrue(Double.isFinite(scene.ship().physicalBody.getPosition().x));
    }

    @Test
    void inwardMuzzleRoundHasNoCollisionFreeTranslationBetweenPlanetAndHull() {
        SurfaceScene scene = facingIntoPlanet(SimulationEnvironment.SOLAR_SYSTEM);
        PhysicalBody probe = muzzleProbe(muzzlePosition(scene.ship()));
        RigidCollisionDetector detector = new RigidCollisionDetector();
        var planetContact = detector.query(probe, MotionTrajectory.capture(probe), scene.planet(), MotionTrajectory.capture(scene.planet()), 0);
        var initialHullContact = detector.query(probe, MotionTrajectory.capture(probe), scene.ship().physicalBody, MotionTrajectory.capture(scene.ship().physicalBody), 0);

        assertTrue(planetContact.isPresent());
        assertEquals(RigidCollisionDetector.Kind.OVERLAPPING, planetContact.orElseThrow().kind(), "The launcher geometry puts this round inside the planet");
        assertTrue(initialHullContact.isEmpty() || initialHullContact.orElseThrow().kind() != RigidCollisionDetector.Kind.OVERLAPPING,
                "The original muzzle point clears the ship, so the planet is the first overlap");

        RigidCollisionDetector.Contact contact = planetContact.orElseThrow();
        double correction = -contact.separation() + 0.001;
        Vec2 position = probe.getPosition();
        probe.setPosition(position.x - contact.normalX() * correction, position.y - contact.normalY() * correction);
        var correctedHullContact = detector.query(probe, MotionTrajectory.capture(probe), scene.ship().physicalBody, MotionTrajectory.capture(scene.ship().physicalBody), 0);

        assertTrue(correctedHullContact.isPresent());
        assertEquals(RigidCollisionDetector.Kind.OVERLAPPING, correctedHullContact.orElseThrow().kind(),
                "Translating the round clear of the planet embeds it in the contacting hull; no free muzzle volume exists");
    }

    @Test
    void rotationalOverlapProjectionReleasesAProjectileCaughtBetweenLandedShipAndPlanet() {
        SurfaceScene scene = facingIntoPlanet(SimulationEnvironment.SOLAR_SYSTEM);
        PhysicalBody projectile = new PhysicalBody(scene.state().identification, StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS);
        Circle projectileGeometry = new Circle(StarterProjectileLauncher.PROJECTILE_RADIUS_METERS);
        projectile.setCollider(new Collider(projectileGeometry));
        projectile.setMassGeometry(projectileGeometry);
        Vec2 planetPosition = scene.planet().getPosition();
        double planetRadius = scene.planet().getCollider().getRadius();
        projectile.setPosition(planetPosition.x + planetRadius + 0.015, planetPosition.y);
        Vec2 planetVelocity = scene.planet().getVelocity();
        double surfaceOffset = planetRadius + 0.015;
        projectile.setVelocity(planetVelocity.x, planetVelocity.y + scene.planet().getAngularVelocity() * surfaceOffset);
        projectile.setAngularVelocity(scene.planet().getAngularVelocity());
        scene.state().physics.bodies.add(projectile);

        RigidCollisionDetector detector = new RigidCollisionDetector();
        var planetOverlap = detector.query(projectile, MotionTrajectory.capture(projectile), scene.planet(), MotionTrajectory.capture(scene.planet()), 0);
        var shipOverlap = detector.query(projectile, MotionTrajectory.capture(projectile), scene.ship().physicalBody, MotionTrajectory.capture(scene.ship().physicalBody), 0);
        assertTrue(planetOverlap.isPresent() && planetOverlap.orElseThrow().separation() < 0);
        assertTrue(shipOverlap.isPresent() && shipOverlap.orElseThrow().separation() < 0,
                "The initial round occupies the gap between the supporting surface and hull");

        GameSimulation simulation = new GameSimulation(scene.state());
        simulation.step(STEP_SECONDS, Map.of());

        assertEquals(STEP_SECONDS, scene.state().getSimulationSeconds(), 1e-12);
        assertTrue(simulation.rigidCollisionWork().overlapCorrections() > 0);
        assertEquals(0, simulation.rigidCollisionWork().convergenceFailures());
        for (RigidCollisionDetector.Contact contact : detector.contactsAtCurrentState(scene.state().physics)) {
            assertTrue(contact.separation() >= -8 * detector.spatialTolerance(contact.a(), contact.b()),
                    "All simultaneous surface, hull and projectile overlaps must be projected: " + contact);
        }
    }

    @Test
    void confinedThreeBodySupportRemainsStableAndReportsActiveSolverWork() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody planet = circle(ids, 1e12, 0, 0, 5);
        PhysicalBody lower = circle(ids, 1, 0, 6, 1);
        PhysicalBody upper = circle(ids, 1, 0, 8, 1);
        RigidCollisionAdvancer advancer = new RigidCollisionAdvancer(registry);
        registry.bodies.add(planet);
        registry.bodies.add(lower);
        registry.bodies.add(upper);

        for (int tick = 0; tick < 20; tick++) {
            lower.addForce(0, -1);
            upper.addForce(0, -1);
            advancer.advance(0.01);
        }

        RigidCollisionAdvancer.Work work = advancer.work();
        assertEquals(6, lower.getPosition().y, 1e-6);
        assertEquals(8, upper.getPosition().y, 1e-6);
        assertEquals(0, lower.getVelocity().y, 1e-8);
        assertEquals(0, upper.getVelocity().y, 1e-8);
        assertTrue(work.trajectoryChecks() > 0, "The active detector must report pair checks");
        assertTrue(work.constraintIterations() > 0, "The active support solver must report its iterations");
        assertTrue(work.integrationSegments() >= 20, "The full requested intervals must be integrated");
        assertEquals(0, work.convergenceFailures());
    }

    @Test
    void rigidCollisionWorkReportsActiveSearchesAndEvents() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        ship.physicalBody.setPosition(-2, 0);
        ship.physicalBody.setHeading(new Angle2D());
        var projectile = new com.angellight.spacegame.physics.PhysicalBody(state.identification, 1);
        projectile.setCollider(new Collider(new Circle(0.1)));
        projectile.setPosition(2, 0);
        projectile.setVelocity(-20, 0);
        state.physics.bodies.add(projectile);
        GameSimulation simulation = new GameSimulation(state);

        simulation.step(0.2, Map.of());

        assertTrue(simulation.rigidCollisionWork().trajectoryChecks() > 0);
        assertTrue(simulation.rigidCollisionWork().sweepIterations() > 0);
        assertTrue(simulation.rigidCollisionWork().impactEvents() > 0);
    }

    private static SurfaceScene facingIntoPlanet() {
        return facingIntoPlanet(SimulationEnvironment.SINGLE_PLANET);
    }

    private static SurfaceScene facingIntoPlanet(SimulationEnvironment environment) {
        GameState state = GameInitializer.create(environment);
        PhysicalBody planet = findPlanet(state);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        Vec2 planetPosition = planet.getPosition();
        double support = ship.physicalBody.getCollider().getGeometry().support(-1, 0);
        double distance = planet.getCollider().getRadius() + support;
        double shipX = planetPosition.x + distance;
        double shipY = planetPosition.y;
        ship.physicalBody.setPosition(shipX, shipY);
        ship.physicalBody.setHeading(new Angle2D(Math.PI));
        ship.physicalBody.setAngularVelocity(planet.getAngularVelocity());
        Vec2 planetVelocity = planet.getVelocity();
        ship.physicalBody.setVelocity(planetVelocity.x, planetVelocity.y + planet.getAngularVelocity() * distance);
        return new SurfaceScene(state, planet, ship, 1, 0);
    }

    private static PhysicalBody findPlanet(GameState state) {
        for (var system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    return body.physicalBody;
                }
            }
        }
        throw new AssertionError("The scenario requires a planetary collider");
    }

    private static CollisionSnapshot.Contact surfaceContact(GameSimulation simulation, SurfaceScene scene) {
        var snapshot = simulation.collisionDiagnostics().get(scene.ship().physicalBody.getID());
        assertNotNull(snapshot);
        for (CollisionSnapshot.Contact contact : snapshot.contacts()) {
            if (contact.otherBodyId() == scene.planet().getID()) {
                return contact;
            }
        }
        throw new AssertionError("The head-on ship must have a measured planetary support contact");
    }

    private static double contactForce(CollisionSnapshot.Contact contact, double axisX, double axisY) {
        return contact.force().x() * axisX + contact.force().y() * axisY;
    }

    private static double thrusterTorque(SpaceShip ship) {
        double torque = 0;
        for (var thruster : ship.getThrusters()) {
            double arm = thruster.mount().x() * thruster.direction().y() - thruster.mount().y() * thruster.direction().x();
            torque += arm * thruster.maximumThrust() * thruster.throttle();
        }
        return torque;
    }

    private static double directionalTorqueCapacity(SpaceShip ship) {
        double positive = 0;
        double negative = 0;
        for (var thruster : ship.getThrusters()) {
            double armTorque = (thruster.mount().x() * thruster.direction().y() - thruster.mount().y() * thruster.direction().x()) * thruster.maximumThrust();
            positive += Math.max(0, armTorque);
            negative += Math.max(0, -armTorque);
        }
        return Math.max(positive, negative);
    }

    private static PhysicalBody circle(IDGenerator ids, double mass, double x, double y, double radius) {
        PhysicalBody body = new PhysicalBody(ids, mass);
        body.setCollider(new Collider(new Circle(radius)));
        body.setPosition(x, y);
        return body;
    }

    private static Vec2 muzzlePosition(SpaceShip ship) {
        Angle2D heading = ship.physicalBody.getHeading();
        Vec2 localMount = new Vec2(ship.physicalBody.getCollider().getGeometry().support(1, 0) + StarterProjectileLauncher.PROJECTILE_RADIUS_METERS + 0.01, StarterProjectileLauncher.MOUNT_HEIGHT_METERS);
        Vec2 mount = heading.rotate(localMount);
        Vec2 position = ship.physicalBody.getPosition();
        return new Vec2(position.x + mount.x, position.y + mount.y);
    }

    private static PhysicalBody muzzleProbe(Vec2 position) {
        IDGenerator probeIds = new IDGenerator();
        PhysicalBody probe = new PhysicalBody(probeIds, StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS);
        probe.setCollider(new Collider(new Circle(StarterProjectileLauncher.PROJECTILE_RADIUS_METERS)));
        probe.setPosition(position);
        return probe;
    }

    private static double cross(double armX, double armY, double forceX, double forceY) {
        return armX * forceY - armY * forceX;
    }

    private record SurfaceScene(GameState state, PhysicalBody planet, SpaceShip ship, double radialX, double radialY) { }

    private record ProjectileFireAction(SurfaceScene scene) implements org.junit.jupiter.api.function.Executable {
        @Override
        public void execute() {
            StarterProjectileLauncher.fire(scene.state(), scene.ship());
        }
    }
}
