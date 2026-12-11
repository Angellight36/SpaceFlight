package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.physics.ImpactStressEstimator;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

/** Reproduces production planet-to-starter-spacecraft impact and nearby conditions. */
class PlanetShipImpactRegressionTest {
    private static final double BASE_SURFACE_ANGLE = 0.7;
    private static final double BASE_HEADING_OFFSET = 1.00468;
    private static final double BASE_ANGULAR_VELOCITY = 20.99483645;
    private static final double BASE_CLOSING_SPEED = 203.418;
    private static final double BASE_DEPTH = 0.0435848961;
    private static final double BASE_TANGENT_SPEED = 2.87180586e-6;
    private static final double BASE_INTERVAL = 1.0 / 2400;
    private static final double STRUCTURAL_SUBDIVISION_RELATIVE_TOLERANCE = 1e-4;
    private static final double STRUCTURAL_EVENT_TIME_TOLERANCE_SECONDS = 1e-6;

    @Test
    void highSpeedPlanetaryImpactAppliesResolvedStressAndFailsByIntegrityDepletion() {
        Scenario beforeFailure = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, -BASE_DEPTH, BASE_TANGENT_SPEED, 1e-8, 0.6, 0.4, CelestialBody.Kind.PLANET);
        GameSimulation shortStep = new GameSimulation(beforeFailure.state());
        shortStep.advance(beforeFailure.dt(), 1, Map.of(beforeFailure.state().getFirstPlayer().id(), intent(beforeFailure.ship())));
        assertFalse(beforeFailure.ship().isWreck(), "The ship remains intact before its impact event is resolved");
        assertEquals(0, shortStep.rigidCollisionWork().searchLimitHits());
        assertEquals(0, shortStep.rigidCollisionWork().convergenceFailures());

        Scenario reported = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, -BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4, CelestialBody.Kind.PLANET);
        GameSimulation simulation = new GameSimulation(reported.state());
        simulation.enableCollisionDiagnostics();
        StructuralIntegrity shipIntegrity = reported.ship().physicalBody.getStructuralIntegrity();
        StructuralIntegrity planetIntegrity = reported.targetBody().physicalBody.getStructuralIntegrity();
        assertEquals(StructuralMaterials.STARTER_SPACECRAFT, shipIntegrity.material());
        assertEquals(StructuralMaterials.PLANETARY_ROCK, planetIntegrity.material());
        assertEquals(0, shipIntegrity.accumulatedStressPascals(), 0, "The incoming free-flight interval starts with empty fatigue history");
        assertEquals(100, shipIntegrity.integrity(), 0, "The starter spacecraft begins with full integrity");
        assertEquals(250_000, shipIntegrity.effectiveYieldStrengthPascals(), 0);
        assertEquals(3_000_000, shipIntegrity.effectiveUltimateStrengthPascals(), 0);
        simulation.advance(reported.dt(), 1, Map.of(reported.state().getFirstPlayer().id(), intent(reported.ship())));

        Scenario subdivided = scenario(BASE_SURFACE_ANGLE, BASE_HEADING_OFFSET, BASE_ANGULAR_VELOCITY, BASE_CLOSING_SPEED, -BASE_DEPTH, BASE_TANGENT_SPEED, BASE_INTERVAL, 0.6, 0.4, CelestialBody.Kind.PLANET);
        GameSimulation subdividedSimulation = new GameSimulation(subdivided.state());
        subdividedSimulation.advance(subdivided.dt(), 100, Map.of(subdivided.state().getFirstPlayer().id(), intent(subdivided.ship())));

        assertTrue(reported.ship().isWreck(), impactReport(reported, simulation));
        assertTrue(subdivided.ship().isWreck(), impactReport(subdivided, subdividedSimulation));
        assertEquals(1, simulation.rigidCollisionAdvance().impactsApplied(), impactReport(reported, simulation));
        List<GameSimulation.ResolvedStructuralImpact> impacts = simulation.resolvedStructuralImpacts();
        List<GameSimulation.ResolvedStructuralImpact> subdividedImpacts = subdividedSimulation.resolvedStructuralImpacts();
        assertEquals(1, impacts.size(), impactReport(reported, simulation));
        assertEquals(1, subdividedImpacts.size(), impactReport(subdivided, subdividedSimulation));
        GameSimulation.ResolvedStructuralImpact impact = impacts.get(0);
        GameSimulation.ResolvedStructuralImpact subdividedImpact = subdividedImpacts.get(0);
        assertEquals(impact.normalImpulseNewtonSeconds(), subdividedImpact.normalImpulseNewtonSeconds(), subdivisionTolerance(impact.normalImpulseNewtonSeconds()));
        assertEquals(impact.tangentialImpulseNewtonSeconds(), subdividedImpact.tangentialImpulseNewtonSeconds(), subdivisionTolerance(impact.tangentialImpulseNewtonSeconds()));
        assertEquals(impact.simulationSeconds(), subdividedImpact.simulationSeconds(), STRUCTURAL_EVENT_TIME_TOLERANCE_SECONDS);
        assertTrue((impact.firstBodyId() == reported.targetBody().physicalBody.getID() && impact.secondBodyId() == reported.ship().physicalBody.getID()) || (impact.secondBodyId() == reported.targetBody().physicalBody.getID() && impact.firstBodyId() == reported.ship().physicalBody.getID()));
        assertEquals(216.285251, impact.normalImpulseNewtonSeconds(), 0.001);
        assertEquals(86.5141002, impact.tangentialImpulseNewtonSeconds(), 0.001);
        assertEquals(0.000211831656, impact.simulationSeconds(), 1e-9);
        assertEquals(-BASE_CLOSING_SPEED, reported.preImpactNormalSpeed(), 1e-9);
        assertEquals(BASE_TANGENT_SPEED, reported.preImpactTangentialSpeed(), 1e-9);
        assertEquals(0.620273739, impact.normalEffectiveMassKilograms(), 1e-6);
        assertEquals(-203.369442, impact.normalSpeedBeforeMetersPerSecond(), 1e-6);
        assertEquals(-0.894610041, impact.tangentialSpeedBeforeMetersPerSecond(), 1e-6);
        assertEquals(40.6738884, impact.normalSpeedAfterMetersPerSecond(), 1e-6);
        ImpactStressEstimator.Estimate estimate = ImpactStressEstimator.estimate(shipIntegrity.material(), planetIntegrity.material(), impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds());
        assertEquals(0.01, estimate.durationSeconds(), 0);
        assertEquals(0.02, estimate.effectiveContactAreaSquareMeters(), 0);
        assertEquals(21_628.5251, estimate.normalForceNewtons(), 0.001);
        assertEquals(8_651.41002, estimate.tangentialForceNewtons(), 0.001);
        assertEquals(23_294.6344, Math.hypot(estimate.normalForceNewtons(), estimate.tangentialForceNewtons()), 0.001);
        assertEquals(1_164_731.72, estimate.stressPascals(), 0.1);
        assertEquals(estimate.stressPascals(), shipIntegrity.estimatedImpactStressPascals(), 0.1);
        StructuralIntegrity subdividedIntegrity = subdivided.ship().physicalBody.getStructuralIntegrity();
        ImpactStressEstimator.Estimate subdividedEstimate = ImpactStressEstimator.estimate(subdividedIntegrity.material(), subdivided.targetBody().physicalBody.getStructuralIntegrity().material(), subdividedImpact.normalImpulseNewtonSeconds(), subdividedImpact.tangentialImpulseNewtonSeconds());
        assertEquals(estimate.stressPascals(), subdividedEstimate.stressPascals(), subdivisionTolerance(estimate.stressPascals()));
        assertTrue(estimate.stressPascals() > shipIntegrity.material().yieldStrengthPascals());
        assertTrue(estimate.stressPascals() < shipIntegrity.material().ultimateStrengthPascals());
        double instantaneousDamage = (estimate.stressPascals() - shipIntegrity.material().yieldStrengthPascals()) / shipIntegrity.material().instantaneousDamageResistance();
        double fatigueDamage = (estimate.stressPascals() - shipIntegrity.material().accumulatedStressCapacityPascals()) / shipIntegrity.material().accumulatedStressDamageResistance();
        assertEquals(45.7365860, instantaneousDamage, 0.01);
        assertEquals(106.473172, fatigueDamage, 0.01);
        assertTrue(instantaneousDamage + fatigueDamage > shipIntegrity.maxIntegrity());
        assertEquals(0, shipIntegrity.integrity(), 0);
        assertEquals(shipIntegrity.integrity(), subdividedIntegrity.integrity(), 0);
        assertEquals(100, shipIntegrity.recentDamage(), 0);
        assertEquals(shipIntegrity.recentDamage(), subdividedIntegrity.recentDamage(), 0);
        assertTrue(shipIntegrity.failed());
        assertFalse(shipIntegrity.catastrophicFailure());
        assertEquals(0.000211831656, shipIntegrity.failureSimulationSeconds(), 1e-9);
        assertEquals(impact.simulationSeconds(), shipIntegrity.failureSimulationSeconds(), 0);
        assertEquals(subdividedImpact.simulationSeconds(), subdividedIntegrity.failureSimulationSeconds(), 0);
        assertEquals(shipIntegrity.failureSimulationSeconds(), subdividedIntegrity.failureSimulationSeconds(), STRUCTURAL_EVENT_TIME_TOLERANCE_SECONDS);
        assertEquals("impact with body #" + reported.targetBody().physicalBody.getID(), shipIntegrity.failureSource());
        assertEquals(reported.dt(), reported.state().getSimulationSeconds(), 1e-14);
        assertEquals(0, simulation.rigidCollisionWork().searchLimitHits(), simulation.rigidCollisionWork().toString());
        assertEquals(0, simulation.rigidCollisionWork().convergenceFailures(), simulation.rigidCollisionWork().toString());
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
            assertEquals(0, simulation.rigidCollisionWork().searchLimitHits(), "parameters=" + java.util.Arrays.toString(values) + " work=" + simulation.rigidCollisionWork());
            assertEquals(0, simulation.rigidCollisionWork().convergenceFailures(), "parameters=" + java.util.Arrays.toString(values) + " work=" + simulation.rigidCollisionWork());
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
        assertEquals(0, simulation.rigidCollisionWork().convergenceFailures(), simulation.rigidCollisionWork().toString());
    }

    private static SpaceShipIntent intent(SpaceShip ship) {
        return new SpaceShipIntent(1, ship.physicalBody.getHeading().getTheta());
    }

    private static double subdivisionTolerance(double value) {
        return Math.abs(value) * STRUCTURAL_SUBDIVISION_RELATIVE_TOLERANCE;
    }

    private static Scenario scenario(double surfaceAngle, double headingOffset, double shipOmega, double closingSpeed, double depth, double tangentSpeed, double dt, double staticFriction, double kineticFriction) {
        return scenario(surfaceAngle, headingOffset, shipOmega, closingSpeed, depth, tangentSpeed, dt, staticFriction, kineticFriction, CelestialBody.Kind.PLANET);
    }

    private static Scenario scenario(double surfaceAngle, double headingOffset, double shipOmega, double closingSpeed, double depth, double tangentSpeed, double dt, double staticFriction, double kineticFriction, CelestialBody.Kind targetKind) {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody targetBody = null;
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == targetKind) {
                    targetBody = body;
                }
            }
        }
        assertNotNull(targetBody);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        PhysicalBody targetPhysicalBody = targetBody.physicalBody;
        PhysicalBody shipBody = ship.physicalBody;
        targetPhysicalBody.getCollider().setFriction(staticFriction, kineticFriction);
        shipBody.getCollider().setFriction(staticFriction, kineticFriction);
        Vec2 targetPosition = targetPhysicalBody.getPosition();
        Vec2 targetVelocity = targetPhysicalBody.getVelocity();
        double heading = surfaceAngle + headingOffset;
        shipBody.setHeading(new Angle2D(heading));
        shipBody.setAngularVelocity(shipOmega);
        Geometry targetGeometry = targetPhysicalBody.getCollider().getGeometry();
        Geometry shipGeometry = shipBody.getCollider().getGeometry();
        double distance = distanceForDepth(targetGeometry, shipGeometry, heading, surfaceAngle, Math.abs(depth));
        double nx = Math.cos(surfaceAngle);
        double ny = Math.sin(surfaceAngle);
        shipBody.setPosition(targetPosition.x + distance * nx, targetPosition.y + distance * ny);
        ContactGeometry geometry = contactGeometry(targetPhysicalBody, shipBody);
        boolean targetIsA = geometry.a().getID() == targetPhysicalBody.getID();
        double targetPointX = targetIsA ? geometry.pointAX() : geometry.pointBX();
        double targetPointY = targetIsA ? geometry.pointAY() : geometry.pointBY();
        double shipPointX = targetIsA ? geometry.pointBX() : geometry.pointAX();
        double shipPointY = targetIsA ? geometry.pointBY() : geometry.pointAY();
        double targetRotationX = -targetPhysicalBody.getAngularVelocity() * targetPointY;
        double targetRotationY = targetPhysicalBody.getAngularVelocity() * targetPointX;
        double shipRotationX = -shipBody.getAngularVelocity() * shipPointY;
        double shipRotationY = shipBody.getAngularVelocity() * shipPointX;
        double nxContact = geometry.nx();
        double nyContact = geometry.ny();
        if (depth < 0) {
            double shipDirection = targetIsA ? 1 : -1;
            shipBody.setPosition(shipBody.getPosition().x + shipDirection * 2 * Math.abs(depth) * nxContact, shipBody.getPosition().y + shipDirection * 2 * Math.abs(depth) * nyContact);
        }
        double targetRelativeX = -closingSpeed * nxContact - tangentSpeed * nyContact;
        double targetRelativeY = -closingSpeed * nyContact + tangentSpeed * nxContact;
        if (targetIsA) {
            shipBody.setVelocity(targetVelocity.x + targetRelativeX + targetRotationX - shipRotationX, targetVelocity.y + targetRelativeY + targetRotationY - shipRotationY);
        }
        else {
            shipBody.setVelocity(targetVelocity.x - targetRelativeX + targetRotationX - shipRotationX, targetVelocity.y - targetRelativeY + targetRotationY - shipRotationY);
        }
        Vec2 shipVelocity = shipBody.getVelocity();
        double relativeX = targetIsA ? shipVelocity.x + shipRotationX - targetVelocity.x - targetRotationX : targetVelocity.x + targetRotationX - shipVelocity.x - shipRotationX;
        double relativeY = targetIsA ? shipVelocity.y + shipRotationY - targetVelocity.y - targetRotationY : targetVelocity.y + targetRotationY - shipVelocity.y - shipRotationY;
        double relativeNormalSpeed = relativeX * nxContact + relativeY * nyContact;
        double relativeTangentialSpeed = -relativeX * nyContact + relativeY * nxContact;
        return new Scenario(state, targetBody, ship, dt, relativeNormalSpeed, relativeTangentialSpeed);
    }

    private static double distanceForDepth(Geometry target, Geometry ship, double heading, double surfaceAngle, double depth) {
        double low = 0;
        double high = target.boundingRadius() + ship.boundingRadius() * 2;
        double nx = Math.cos(surfaceAngle);
        double ny = Math.sin(surfaceAngle);
        for (int iteration = 0; iteration < 80; iteration++) {
            double middle = (low + high) * 0.5;
            double separation = ConvexContact.separation(target, 0, 0, 0, ship, heading, middle * nx, middle * ny);
            if (separation < -depth) {
                low = middle;
            }
            else {
                high = middle;
            }
        }
        return (low + high) * 0.5;
    }

    private static ContactGeometry contactGeometry(PhysicalBody a, PhysicalBody b) {
        PhysicalBody first = a.getID() < b.getID() ? a : b;
        PhysicalBody second = a.getID() < b.getID() ? b : a;
        RigidCollisionDetector.Contact contact = new RigidCollisionDetector().query(first, MotionTrajectory.capture(first), second, MotionTrajectory.capture(second), 0).orElseThrow();
        Vec2 firstPosition = first.getPosition();
        Vec2 secondPosition = second.getPosition();
        return new ContactGeometry(first, second, contact.normalX(), contact.normalY(), contact.pointX() - firstPosition.x, contact.pointY() - firstPosition.y, contact.pointX() - secondPosition.x, contact.pointY() - secondPosition.y);
    }

    private static String impactReport(Scenario scenario, GameSimulation simulation) {
        StructuralIntegrity shipIntegrity = scenario.ship().physicalBody.getStructuralIntegrity();
        StructuralIntegrity planetIntegrity = scenario.targetBody().physicalBody.getStructuralIntegrity();
        StringBuilder report = new StringBuilder();
        report.append(String.format(Locale.ROOT, "Pre-impact contact velocity: normal %.9g m/s, tangent %.9g m/s%n", scenario.preImpactNormalSpeed(), scenario.preImpactTangentialSpeed()));
        report.append(String.format(Locale.ROOT, "Impact event count %d, time %.9g s, source %s%n", simulation.rigidCollisionAdvance().impactsApplied(), shipIntegrity.lastImpactSimulationSeconds(), shipIntegrity.lastImpactSource()));
        report.append(String.format(Locale.ROOT, "Ship material %s%nPlanet material %s%n", shipIntegrity.material(), planetIntegrity.material()));
        report.append(String.format(Locale.ROOT, "Integrity %.9g -> %.9g, yield %.9g -> %.9g Pa, ultimate %.9g -> %.9g Pa%n", 100.0, shipIntegrity.integrity(), shipIntegrity.material().yieldStrengthPascals(), shipIntegrity.effectiveYieldStrengthPascals(), shipIntegrity.material().ultimateStrengthPascals(), shipIntegrity.effectiveUltimateStrengthPascals()));
        report.append(String.format(Locale.ROOT, "Last damage %.9g from %s at %.9g s; impact estimate %.9g N / %.9g Pa%n", shipIntegrity.recentDamage(), shipIntegrity.recentDamageSource(), shipIntegrity.recentDamageSimulationSeconds(), shipIntegrity.estimatedImpactForceNewtons(), shipIntegrity.estimatedImpactStressPascals()));
        for (GameSimulation.ResolvedStructuralImpact impact : simulation.resolvedStructuralImpacts()) {
            if ((impact.firstBodyId() == scenario.targetBody().physicalBody.getID() && impact.secondBodyId() == scenario.ship().physicalBody.getID()) || (impact.secondBodyId() == scenario.targetBody().physicalBody.getID() && impact.firstBodyId() == scenario.ship().physicalBody.getID())) {
                ImpactStressEstimator.Estimate estimate = ImpactStressEstimator.estimate(shipIntegrity.material(), planetIntegrity.material(), impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds());
                double instantaneousDamage = Math.max(0, estimate.stressPascals() - shipIntegrity.material().yieldStrengthPascals()) / shipIntegrity.material().instantaneousDamageResistance();
                double exposure = estimate.stressPascals() >= shipIntegrity.material().minStressToCountTowardsAccumulation() ? estimate.stressPascals() : 0;
                double singleHitFatigueDamage = Math.max(0, exposure - shipIntegrity.material().accumulatedStressCapacityPascals()) / shipIntegrity.material().accumulatedStressDamageResistance();
                report.append(String.format(Locale.ROOT, "Resolved impulse normal %.9g Ns, tangent %.9g Ns at %.9g s, effective mass %.9g kg%n", impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds(), impact.simulationSeconds(), impact.normalEffectiveMassKilograms()));
                report.append(String.format(Locale.ROOT, "Resolved contact velocity normal %.9g m/s and tangent %.9g m/s before, normal %.9g m/s after%n", impact.normalSpeedBeforeMetersPerSecond(), impact.tangentialSpeedBeforeMetersPerSecond(), impact.normalSpeedAfterMetersPerSecond()));
                report.append(String.format(Locale.ROOT, "Estimate settings duration %.9g s, area %.9g m^2; forces %.9g / %.9g N, stress %.9g Pa%n", estimate.durationSeconds(), estimate.effectiveContactAreaSquareMeters(), estimate.normalForceNewtons(), estimate.tangentialForceNewtons(), estimate.stressPascals()));
                report.append(String.format(Locale.ROOT, "Damage contributions: instantaneous %.9g, accumulated-fatigue %.9g (empty pre-impact history)%n", instantaneousDamage, singleHitFatigueDamage));
            }
        }
        return report.toString();
    }

    private record Scenario(GameState state, CelestialBody targetBody, SpaceShip ship, double dt, double preImpactNormalSpeed, double preImpactTangentialSpeed) { }
    private record ContactGeometry(PhysicalBody a, PhysicalBody b, double nx, double ny, double pointAX, double pointAY, double pointBX, double pointBY) { }
}
