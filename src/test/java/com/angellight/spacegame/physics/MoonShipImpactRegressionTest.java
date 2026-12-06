package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.network.ServerLoop;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

/** Reproduces the production Moon-to-starter-spacecraft impact and nearby conditions. */
class MoonShipImpactRegressionTest {
    private static final double BASE_SURFACE_ANGLE = 0.7;
    private static final double BASE_HEADING_OFFSET = 1.00468;
    private static final double BASE_ANGULAR_VELOCITY = 20.99483645;
    private static final double BASE_CLOSING_SPEED = 203.418;
    private static final double BASE_DEPTH = 0.0435848961;
    private static final double BASE_TANGENT_SPEED = 2.87180586e-6;
    private static final double BASE_INTERVAL = 1.0 / 2400;

    @Test
    void reproducesTheReportedStateBeforeFailureAndCompletesThroughMaterialFailure() {
        Scenario beforeFailure = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, 1e-8, 0.6, 0.4);
        GameSimulation shortStep = new GameSimulation(beforeFailure.state());
        shortStep.advance(beforeFailure.dt(), 1, Map.of(beforeFailure.state().getFirstPlayer().id(), intent(beforeFailure.ship())));
        assertFalse(beforeFailure.ship().isWreck(), "The original depth is below the spacecraft's deformation limit");
        assertTrue(shortStep.collisionWork().forceEvaluations() < 10_000);

        Scenario reported = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4);
        GameSimulation simulation = new GameSimulation(reported.state());
        simulation.enableCollisionDiagnostics();
        simulation.advance(reported.dt(), 1, Map.of(reported.state().getFirstPlayer().id(), intent(reported.ship())));

        assertTrue(reported.ship().isWreck(), "The full production-sized interval reaches the spacecraft material failure boundary");
        assertEquals(reported.dt(), reported.state().getSimulationSeconds(), 1e-14);
        assertTrue(simulation.collisionWork().forceEvaluations() < 10_000, simulation.collisionWork().toString());
        assertTrue(simulation.collisionWork().numericalSegments() + simulation.collisionWork().analyticalSegments() < 500, simulation.collisionWork().toString());
        assertTrue(totalFrictionLoss(simulation) > 0, "Captured slip contributes friction-energy diagnostics without a false force vector");
    }

    @Test
    void nearbyImpactAndMaterialSweepAdvancesWithoutRefinementExhaustion() {
        double[][] cases = {
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, 198, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, 209, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, 20.7, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, 21.3, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.5, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.9, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, 0.95, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, 1.06, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, 0, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, Math.PI / 4, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, Math.PI / 2, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, 0.02, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, 0.08, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, 0.1, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, 0, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, 0.05, BASE_INTERVAL, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, 1.0 / 4800, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, 1.0 / 1200, 0.6, 0.4},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.2, 0.1},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.4, 0.2},
            {0.7, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.8, 0.6}
        };
        for (double[] values : cases) {
            Scenario scenario = scenario(values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7], values[8]);
            GameSimulation simulation = new GameSimulation(scenario.state());
            simulation.advance(scenario.dt(), 1, Map.of(scenario.state().getFirstPlayer().id(), intent(scenario.ship())));
            assertEquals(scenario.dt(), scenario.state().getSimulationSeconds(), Math.max(1e-14, scenario.dt() * 1e-10));
            assertTrue(simulation.collisionWork().forceEvaluations() < 20_000, "parameters=" + java.util.Arrays.toString(values) + " work=" + simulation.collisionWork());
            assertTrue(simulation.collisionWork().numericalSegments() + simulation.collisionWork().analyticalSegments() < 2_000, "parameters=" + java.util.Arrays.toString(values) + " work=" + simulation.collisionWork());
        }
    }

    @Test
    void impactWithProportionalAndDerivativeSteeringActiveAdvances() {
        Scenario scenario = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4);
        double initialOmega = scenario.ship().physicalBody.getAngularVelocity();
        double requestedHeading = scenario.ship().physicalBody.getHeading().getTheta() + 0.25;
        GameSimulation simulation = new GameSimulation(scenario.state());
        simulation.advance(scenario.dt(), 1, Map.of(scenario.state().getFirstPlayer().id(), new SpaceShipIntent(1, requestedHeading)));
        assertEquals(scenario.dt(), scenario.state().getSimulationSeconds(), 1e-14);
        assertTrue(Math.abs(scenario.ship().physicalBody.getAngularVelocity() - initialOmega) > 1e-6, "PD steering torque is integrated during the impact");
        assertTrue(simulation.collisionWork().forceEvaluations() < 20_000, simulation.collisionWork().toString());
    }

    @Test
    void serverLatchesCollisionFaultAtLastCompletedTickAndClearsPreparedForces() {
        Scenario scenario = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, BASE_DEPTH, BASE_TANGENT_SPEED, 1e-8, 0.6, 0.4);
        scenario.moon().physicalBody.getCollider().setMaterial(new CollisionMaterial(Double.MAX_VALUE, Double.MAX_VALUE, 0.1, false, 0));
        scenario.ship().physicalBody.getCollider().setMaterial(new CollisionMaterial(Double.MAX_VALUE, Double.MAX_VALUE, 0.1, false, 0));
        try (InProcessTransport transport = InProcessTransport.listen(TransportOptions.DEFAULT)) {
            ServerLoop server = new ServerLoop(scenario.state(), transport, 1);
            server.update(1e-8);
            assertNotNull(server.getSimulationFault());
            assertTrue(server.getSimulationFault().getMessage().contains("referenceFrameOwner"));
            assertEquals(0, scenario.state().getSimulationSeconds());
            for (PhysicalBody body : scenario.state().physics.bodies) {
                assertEquals(0, body.getAccumulatedForce().x);
                assertEquals(0, body.getAccumulatedForce().y);
                assertEquals(0, body.getAccumulatedTorque());
            }
            server.update(1e-8);
            assertEquals(0, scenario.state().getSimulationSeconds(), "A latched collision failure must pause later server ticks");
        }
    }

    private static SpaceShipIntent intent(SpaceShip ship) {
        return new SpaceShipIntent(1, ship.physicalBody.getHeading().getTheta());
    }

    private static Scenario scenario(double surfaceAngle, double headingOffset, double shipOmega, double closingSpeed, double depth, double tangentSpeed, double dt, double staticFriction, double kineticFriction) {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody moon = null;
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.MOON) {
                    moon = body;
                }
            }
        }
        assertNotNull(moon);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        PhysicalBody moonBody = moon.physicalBody;
        PhysicalBody shipBody = ship.physicalBody;
        moonBody.getCollider().setFriction(staticFriction, kineticFriction);
        shipBody.getCollider().setFriction(staticFriction, kineticFriction);
        Vec2 moonPosition = moonBody.getPosition();
        Vec2 moonVelocity = moonBody.getVelocity();
        double heading = surfaceAngle + headingOffset;
        shipBody.setHeading(new Angle2D(heading));
        shipBody.setAngularVelocity(shipOmega);
        Geometry moonGeometry = moonBody.getCollider().getGeometry();
        Geometry shipGeometry = shipBody.getCollider().getGeometry();
        double distance = distanceForDepth(moonGeometry, shipGeometry, heading, surfaceAngle, depth);
        double nx = Math.cos(surfaceAngle);
        double ny = Math.sin(surfaceAngle);
        shipBody.setPosition(moonPosition.x + distance * nx, moonPosition.y + distance * ny);
        CollisionDiagnostics.Geometry geometry = contactGeometry(moonBody, shipBody);
        double contactAx = moonBody.getAngularVelocity() * geometry.pointAY();
        double contactAy = -moonBody.getAngularVelocity() * geometry.pointAX();
        double contactBx = shipBody.getAngularVelocity() * geometry.pointBY();
        double contactBy = -shipBody.getAngularVelocity() * geometry.pointBX();
        double nxContact = geometry.nx();
        double nyContact = geometry.ny();
        double relativeX = -closingSpeed * nxContact - tangentSpeed * nyContact;
        double relativeY = -closingSpeed * nyContact + tangentSpeed * nxContact;
        shipBody.setVelocity(moonVelocity.x + relativeX + contactBx - contactAx, moonVelocity.y + relativeY + contactBy - contactAy);
        return new Scenario(state, moon, ship, dt);
    }

    private static double distanceForDepth(Geometry moon, Geometry ship, double heading, double surfaceAngle, double depth) {
        double low = 0;
        double high = moon.boundingRadius() + ship.boundingRadius() * 2;
        double nx = Math.cos(surfaceAngle);
        double ny = Math.sin(surfaceAngle);
        for (int iteration = 0; iteration < 80; iteration++) {
            double middle = (low + high) * 0.5;
            double separation = ConvexContact.separation(moon, 0, 0, 0, ship, heading, middle * nx, middle * ny);
            if (separation < -depth) {
                low = middle;
            }
            else {
                high = middle;
            }
        }
        return (low + high) * 0.5;
    }

    private static CollisionDiagnostics.Geometry contactGeometry(PhysicalBody a, PhysicalBody b) {
        if (a.getID() < b.getID()) {
            return ContactInterval.currentGeometry(a, b);
        }
        return ContactInterval.currentGeometry(b, a);
    }

    private static double totalFrictionLoss(GameSimulation simulation) {
        double loss = 0;
        for (var snapshot : simulation.collisionDiagnostics().values()) {
            for (var contact : snapshot.contacts()) {
                if (contact.frictionLoss().isPresent()) {
                    loss += contact.frictionLoss().getAsDouble();
                }
            }
        }
        return loss;
    }

    private record Scenario(GameState state, CelestialBody moon, SpaceShip ship, double dt) { }
}
