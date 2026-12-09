package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

class RestingSurfaceTest {
    @Test
    void surfaceWreckRemainsCollidableWhileAnotherShipRespondsToItsOwnIntent() {
        GameState state = resting(true);
        var wreck = state.getFirstPlayer().spacecraft();
        wreck.becomeWreck();
        PhysicalBody probe = new PhysicalBody(state.identification, 1);
        probe.setCollider(new Collider(new com.angellight.spacegame.geometry.Circle(0.1)));
        probe.setPosition(wreck.physicalBody.getPosition());
        assertTrue(new RigidCollisionDetector().query(wreck.physicalBody, MotionTrajectory.capture(wreck.physicalBody), probe, MotionTrajectory.capture(probe), 0).isPresent(), "A structural wreck remains an active rigid collider");
        var flying = new com.angellight.spacegame.ship.SpaceShip(state.identification, state.physics);
        state.addPlayer(2, flying);
        flying.physicalBody.setPosition(0, 510000);
        flying.physicalBody.setHeading(new Angle2D());
        flying.physicalBody.setVelocity(0, 0);
        GameSimulation simulation = new GameSimulation(state);
        for (int tick = 0; tick < 120; tick++) simulation.step(1d / 240, Map.of(2L, new com.angellight.spacegame.ship.SpaceShipIntent(1, 0)));
        assertTrue(flying.physicalBody.getVelocity().x > 2);
        assertFalse(flying.isWreck());
        assertEquals(0, wreck.getThrust().x);
        assertEquals(0.5, state.getSimulationSeconds(), 1e-12);
    }

    @Test
    void rotatingSurfaceRemainsBoundedAndStationaryRelativeToTheSurfaceForTenSeconds() {
        GameState state = resting(true);
        GameSimulation simulation = new GameSimulation(state);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        long checks = 0;
        for (int tick = 0; tick < 2400; tick++) {
            simulation.step(1d / 240, Map.of());
            checks += simulation.rigidCollisionWork().trajectoryChecks();
        }
        var p = ship.getPosition();
        var center = planet.getPosition();
        var v = ship.getVelocity();
        var primary = planet.getVelocity();
        double omega = planet.getAngularVelocity();
        double relativeSpeed = Math.hypot(v.x - primary.x + omega * (p.y - center.y), v.y - primary.y - omega * (p.x - center.x));
        assertTrue(relativeSpeed < 1e-4, "surface-relative center speed=" + relativeSpeed + ", angular delta=" + (ship.getAngularVelocity() - omega));
        assertTrue(Math.abs(ship.getAngularVelocity() - omega) < 1e-4);
        assertTrue(Math.abs(contactTangentialSpeed(state, ship, planet)) < 1e-4, "Contact point must remain stationary relative to the rotating surface");
        double relativeAngularVelocity = ship.getAngularVelocity() - omega;
        double relativeEnergy = 0.5 * ship.getMass() * relativeSpeed * relativeSpeed + 0.5 * ship.getMomentOfInertia() * relativeAngularVelocity * relativeAngularVelocity;
        assertTrue(relativeEnergy < 1e-3, "Resting support must not accumulate relative kinetic energy");
        assertTrue(Math.abs(planet.getCoordinateFrame().getPos(ship).y) < 0.001);
        assertFalse(state.getFirstPlayer().spacecraft().isWreck());
        assertTrue(checks < 2400 * 1000L, "Resting support should use local refinement rather than thousands of sweep searches per tick");
    }

    @Test
    void staticSupportBalancesSustainedTangentialThrustBelowTheFrictionLimit() {
        GameState state = resting(true);
        GameSimulation simulation = new GameSimulation(state);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        double mass = ship.getMass();
        for (int tick = 0; tick < 240; tick++) {
            ship.addForce(0, mass * 0.1);
            simulation.step(1d / 240, Map.of());
        }
        var surfaceVelocity = planet.getCoordinateFrame().getVel(ship);
        assertEquals(0, surfaceVelocity.x, 1e-3, "surface-relative radial velocity");
        assertEquals(0, surfaceVelocity.y, 1e-3, "surface-relative tangential velocity");
        assertTrue(Math.abs(contactTangentialSpeed(state, ship, planet)) < 1e-3, "Sustained tangential thrust must remain within static support");
    }

    @Test
    void kineticFrictionDeceleratesSlidingContactAndTransitionsToStaticSupportWithoutReversal() {
        GameState state = resting(true);
        GameSimulation simulation = new GameSimulation(state);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        var velocity = ship.getVelocity();
        ship.setVelocity(velocity.x, velocity.y + 0.1);
        double initialSlip = contactTangentialSpeed(state, ship, planet);
        double initialRelativeEnergy = surfaceRelativeEnergy(planet, ship);
        for (int tick = 0; tick < 24; tick++) simulation.step(1d / 240, Map.of());
        double earlySlip = contactTangentialSpeed(state, ship, planet);
        assertTrue(Math.abs(earlySlip) < Math.abs(initialSlip), "Sliding friction must reduce contact-point slip");
        assertTrue(earlySlip * initialSlip >= 0, "Kinetic friction must not reverse slip in one interval");
        for (int tick = 24; tick < 2400; tick++) simulation.step(1d / 240, Map.of());
        double finalSlip = contactTangentialSpeed(state, ship, planet);
        assertTrue(Math.abs(finalSlip) < 0.05, "A stopped contact must be recaptured by static friction; slip=" + finalSlip);
        assertTrue(surfaceRelativeEnergy(planet, ship) < initialRelativeEnergy, "Friction must dissipate relative kinetic energy");
    }

    @Test
    void staticFrictionLimitTransitionsToSlidingWhenThrustExceedsSupport() {
        GameState state = resting(true);
        GameSimulation simulation = new GameSimulation(state);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        ship.addForce(0, ship.getMass() * 100);

        simulation.step(0.1, Map.of());

        assertTrue(contactTangentialSpeed(state, ship, planet) > 1, "Thrust above the static Coulomb limit must initiate sliding");
    }

    @Test
    void parentedAndUniverseCoordinatesProduceTheSameContactMotion() {
        GameState parented = resting(true);
        GameState inertial = resting(false);
        GameSimulation first = new GameSimulation(parented);
        GameSimulation second = new GameSimulation(inertial);
        for (int tick = 0; tick < 24; tick++) {
            first.step(1d / 240, Map.of());
            second.step(1d / 240, Map.of());
            PhysicalBody a = parented.getFirstPlayer().spacecraft().physicalBody;
            PhysicalBody b = inertial.getFirstPlayer().spacecraft().physicalBody;
            assertEquals(b.getPosition().x, a.getPosition().x, 2e-7);
            assertEquals(b.getPosition().y, a.getPosition().y, 2e-7);
            assertEquals(b.getVelocity().x, a.getVelocity().x, 2e-7);
            assertEquals(b.getVelocity().y, a.getVelocity().y, 2e-7);
            assertEquals(b.getAngularVelocity(), a.getAngularVelocity(), 2e-7);
        }
        assertTrue(first.rigidCollisionWork().trajectoryChecks() < 1000, "Resting contact must not repeatedly exhaust conservative sweep scans");
    }

    @Test
    void kineticSurfaceFrictionMatchesAcrossParentedAndUniverseFrames() {
        GameState parented = resting(true);
        GameState inertial = resting(false);
        PhysicalBody parentedPlanet = parented.physics.bodies.get(0);
        PhysicalBody inertialPlanet = inertial.physics.bodies.get(0);
        PhysicalBody parentedShip = parented.getFirstPlayer().spacecraft().physicalBody;
        PhysicalBody inertialShip = inertial.getFirstPlayer().spacecraft().physicalBody;
        parentedShip.setVelocity(parentedShip.getVelocity().x, parentedShip.getVelocity().y + 0.2);
        inertialShip.setVelocity(inertialShip.getVelocity().x, inertialShip.getVelocity().y + 0.2);
        GameSimulation first = new GameSimulation(parented);
        GameSimulation second = new GameSimulation(inertial);

        for (int tick = 0; tick < 24; tick++) {
            first.step(1d / 240, Map.of());
            second.step(1d / 240, Map.of());
            assertEquals(inertialShip.getPosition().x, parentedShip.getPosition().x, 2e-7);
            assertEquals(inertialShip.getPosition().y, parentedShip.getPosition().y, 2e-7);
            assertEquals(inertialShip.getVelocity().x, parentedShip.getVelocity().x, 2e-7);
            assertEquals(inertialShip.getVelocity().y, parentedShip.getVelocity().y, 2e-7);
            assertEquals(inertialShip.getAngularVelocity(), parentedShip.getAngularVelocity(), 2e-7);
        }

        assertTrue(Math.abs(contactTangentialSpeed(parented, parentedShip, parentedPlanet)) < 0.2);
        assertTrue(Math.abs(contactTangentialSpeed(inertial, inertialShip, inertialPlanet)) < 0.2);
    }

    @Test
    void parentRotationDoesNotAddAnExtraTranslationOrRotateFreeFlightVelocity() {
        for (boolean contact : new boolean[] {false, true}) {
            GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
            PhysicsRegistry registry = state.physics;
            PhysicalBody parent = new PhysicalBody(state.identification, 1);
            PhysicalBody child = new PhysicalBody(state.identification, 1);
            parent.setAngularVelocity(0.5);
            child.setReferenceFrame(parent.getCoordinateFrame());
            child.setPosition(100, 0);
            child.setVelocity(0, 0);
            registry.bodies.add(child);
            registry.bodies.add(parent);
            if (contact) {
                parent.setCollider(new CircleCollider(1));
                child.setCollider(new CircleCollider(1));
                child.setPosition(2, 0);
                child.setVelocity(0, 0);
                new GameSimulation(state).step(0.1, Map.of());
            } else {
                registry.update(0.1);
            }
            assertEquals(contact ? 2 : 100, child.getPosition().x, 1e-12);
            assertEquals(0, child.getPosition().y, 1e-12);
            assertEquals(0, child.getVelocity().x, 1e-12);
            assertEquals(0, child.getVelocity().y, 1e-12);
        }
    }

    private static GameState resting(boolean parented) {
        GameState state = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        if (!parented) {
            ship.setReferenceFrame(ReferenceFrame.universe());
        }
        double radius = planet.getCollider().getRadius() + ship.getCollider().getGeometry().support(-1, 0) + ship.getCenterOfMass().x();
        ship.setHeading(new Angle2D());
        ship.setPosition(radius, 0);
        ship.setVelocity(0, planet.getAngularVelocity() * radius);
        ship.setAngularVelocity(planet.getAngularVelocity());
        return state;
    }

    private static double contactTangentialSpeed(GameState state, PhysicalBody ship, PhysicalBody planet) {
        List<RigidCollisionDetector.Contact> contacts = new RigidCollisionDetector().contactsAtCurrentState(state.physics);
        for (RigidCollisionDetector.Contact contact : contacts) {
            if (!((contact.a() == ship && contact.b() == planet) || (contact.a() == planet && contact.b() == ship))) {
                continue;
            }
            PhysicalBody a = contact.a();
            PhysicalBody b = contact.b();
            Vec2 positionA = a.getPosition();
            Vec2 positionB = b.getPosition();
            Vec2 velocityA = a.getVelocity();
            Vec2 velocityB = b.getVelocity();
            double armAX = contact.pointX() - positionA.x;
            double armAY = contact.pointY() - positionA.y;
            double armBX = contact.pointX() - positionB.x;
            double armBY = contact.pointY() - positionB.y;
            double pointVelocityAX = velocityA.x - a.getAngularVelocity() * armAY;
            double pointVelocityAY = velocityA.y + a.getAngularVelocity() * armAX;
            double pointVelocityBX = velocityB.x - b.getAngularVelocity() * armBY;
            double pointVelocityBY = velocityB.y + b.getAngularVelocity() * armBX;
            double tangentX = -contact.normalY();
            double tangentY = contact.normalX();
            return (pointVelocityBX - pointVelocityAX) * tangentX + (pointVelocityBY - pointVelocityAY) * tangentY;
        }
        throw new AssertionError("The supported ship must still have a surface contact");
    }

    private static double surfaceRelativeEnergy(PhysicalBody planet, PhysicalBody ship) {
        Vec2 velocity = planet.getCoordinateFrame().getVel(ship);
        double angularVelocity = ship.getAngularVelocity() - planet.getAngularVelocity();
        return 0.5 * ship.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y) + 0.5 * ship.getMomentOfInertia() * angularVelocity * angularVelocity;
    }
}
