package com.angellight.spacegame.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;

/** Checks the PD response and confirms the allocator can only use mounted propulsion. */
class FlightControllerTest {
    @Test
    void proportionalCorrectionUsesShortestAngularDifferenceAcrossWraparound() {
        PhysicalBody body = new PhysicalBody(new IDGenerator(), 1);
        body.setHeading(new Angle2D(2 * Math.PI - 0.1));
        FlightController controller = new FlightController(new FlightController.Configuration(10, 0));
        double torque = controller.requestTorque(body, new SpaceShipIntent(0.2, 0.1));
        assertEquals(2 * body.getMomentOfInertia(), torque, 1e-12);
    }

    @Test
    void derivativeCorrectionUsesAngularVelocityRelativeToHeadingReference() {
        PhysicalBody body = new PhysicalBody(new IDGenerator(), 1);
        FlightController controller = new FlightController(new FlightController.Configuration(4, 3));
        body.setAngularVelocity(0.5);
        double turningTowardTarget = controller.requestTorque(body, new SpaceShipIntent(0.2, 1));
        body.setAngularVelocity(-0.5);
        double turningAwayFromTarget = controller.requestTorque(body, new SpaceShipIntent(0.2, 1));
        assertTrue(turningTowardTarget < turningAwayFromTarget);
        body.setAngularVelocity(2.5);
        double relativeRate = controller.requestTorque(body, new SpaceShipIntent(0.2, 0, 2));
        assertEquals(-1.5 * body.getMomentOfInertia(), relativeRate, 1e-12);
    }

    @Test
    void controllerRejectsInvalidGainsAndReturnsNoTorqueWhenReleased() {
        assertThrows(IllegalArgumentException.class, new InvalidConfiguration());
        PhysicalBody body = new PhysicalBody(new IDGenerator(), 1);
        body.setAngularVelocity(9);
        FlightController controller = new FlightController(FlightController.Configuration.STARTER);
        assertEquals(0, controller.requestTorque(body, SpaceShipIntent.NONE));
    }

    @Test
    void allocationRespectsMountedLimitsAndPreservesRequestedAccelerationBudget() {
        Thruster upper = new Thruster(new Point(-0.4, 0.28), new Point(1, 0), 2.5);
        Thruster lower = new Thruster(new Point(-0.4, -0.28), new Point(1, 0), 2.5);
        ThrusterAllocator allocator = new ThrusterAllocator(List.of(upper, lower));
        assertEquals(0.7, allocator.getTorqueCapacity(), 1e-12);
        allocator.allocate(2.5, 20);
        assertTrue(allocator.getAllocatedTorque() > 0);
        assertTrue(allocator.getAllocatedTorque() <= allocator.getTorqueCapacity());
        assertTrue(allocator.getAllocatedForce(0) <= upper.maximumThrust());
        assertTrue(allocator.getAllocatedForce(1) <= lower.maximumThrust());
        assertTrue(allocator.getAllocatedForce(0) + allocator.getAllocatedForce(1) <= 2.5 + 1e-12);
        assertTrue(allocator.getAllocatedForce(1) > allocator.getAllocatedForce(0));

        allocator.allocate(0, 20);
        assertEquals(0, allocator.getAllocatedForce(0));
        assertEquals(0, allocator.getAllocatedForce(1));
        assertEquals(0, allocator.getAllocatedTorque());
    }

    @Test
    void steeringSettlesWithoutUnboundedOvershootAcrossUpdateScales() {
        for (int substeps : new int[] {1, 10, 100}) {
            for (double timeAcceleration : new double[] {0.25, 1, 4}) {
                FlightRun result = runSteering(substeps, timeAcceleration, 1.1, 0.4, -0.35);
                assertTrue(result.finalError() < 0.02, substeps + " substeps at " + timeAcceleration + "x left " + result.finalError() + " rad error");
                assertTrue(result.finalAngularSpeed() < 0.02, substeps + " substeps at " + timeAcceleration + "x left " + result.finalAngularSpeed() + " rad/s");
                assertTrue(result.maximumOvershoot() < 0.12, substeps + " substeps at " + timeAcceleration + "x overshot by " + result.maximumOvershoot() + " rad");
                assertTrue(result.settlingTime() < 4, substeps + " substeps at " + timeAcceleration + "x settled at " + result.settlingTime() + " s");
            }
        }
    }

    @Test
    void derivativeBrakesRotationTowardAndAwayFromTarget() {
        FlightRun approaching = runSteering(10, 1, 1.1, 0.4, -0.8);
        FlightRun receding = runSteering(10, 1, 1.1, 0.4, 0.8);
        assertTrue(Double.isFinite(approaching.maximumAngularSpeed()));
        assertTrue(Double.isFinite(receding.maximumAngularSpeed()));
        assertTrue(approaching.finalError() < 0.02);
        assertTrue(receding.finalError() < 0.02);
    }

    private static FlightRun runSteering(int subdivisions, double acceleration, double startHeading, double targetHeading, double initialAngularVelocity) {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(ids);
        SpaceShip ship = new SpaceShip(ids, physics);
        ship.physicalBody.setHeading(new Angle2D(startHeading));
        ship.physicalBody.setAngularVelocity(initialAngularVelocity);
        physics.bodies.add(ship.physicalBody);
        SpaceShipIntent command = new SpaceShipIntent(0.7, targetHeading);
        double baseUpdate = 1d / 240;
        double total = 8;
        double update = baseUpdate * acceleration;
        int updates = (int) Math.ceil(total / update);
        double simulated = 0;
        double maximumOvershoot = 0;
        double maximumAngularSpeed = Math.abs(initialAngularVelocity);
        double settlingTime = Double.POSITIVE_INFINITY;
        for (int tick = 0; tick < updates; tick++) {
            double interval = Math.min(update, total - simulated);
            if (interval <= 0) {
                break;
            }
            double dt = interval / subdivisions;
            for (int step = 0; step < subdivisions; step++) {
                ship.updateForces(command);
                physics.update(dt);
            }
            simulated += interval;
            double error = angleDifference(targetHeading, ship.physicalBody.getHeading().getTheta());
            if (Math.signum(error) != Math.signum(angleDifference(targetHeading, startHeading))) {
                maximumOvershoot = Math.max(maximumOvershoot, Math.abs(error));
            }
            maximumAngularSpeed = Math.max(maximumAngularSpeed, Math.abs(ship.physicalBody.getAngularVelocity()));
            if (settlingTime == Double.POSITIVE_INFINITY && Math.abs(error) < 0.02 && Math.abs(ship.physicalBody.getAngularVelocity()) < 0.02) {
                settlingTime = simulated;
            }
        }
        double finalError = Math.abs(angleDifference(targetHeading, ship.physicalBody.getHeading().getTheta()));
        return new FlightRun(finalError, Math.abs(ship.physicalBody.getAngularVelocity()), maximumOvershoot, settlingTime, maximumAngularSpeed);
    }

    private static double angleDifference(double target, double current) {
        double difference = target - current;
        return Math.atan2(Math.sin(difference), Math.cos(difference));
    }

    private record FlightRun(double finalError, double finalAngularSpeed, double maximumOvershoot, double settlingTime, double maximumAngularSpeed) { }

    private static final class InvalidConfiguration implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { new FlightController.Configuration(0, 1); }
    }
}
