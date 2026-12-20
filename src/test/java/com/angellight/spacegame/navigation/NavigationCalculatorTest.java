package com.angellight.spacegame.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

class NavigationCalculatorTest {
    @Test
    void relativeAxesAndSurfaceMotionUseSeparateDefinitions() {
        PhysicsSnapshot targetState = physics(10, 0, 2, 0, Math.PI / 2, 1, OptionalDouble.of(2));
        BodyReference target = new BodyReference(new EntityIdentity(20, "Target"), targetState, 2);
        PhysicsSnapshot shipState = physics(20, 0, 2, 3, 0, 0, OptionalDouble.of(1));

        NavigationReadout universe = calculate(21, shipState, target, VelocityRepresentation.UNIVERSE);
        assertVector(universe.displayedVelocity(), 2, 3);
        NavigationReadout inertial = calculate(21, shipState, target, VelocityRepresentation.TARGET_UNIVERSE_AXES);
        assertVector(inertial.displayedVelocity(), 0, 3);
        NavigationReadout rotating = calculate(21, shipState, target, VelocityRepresentation.TARGET_ROTATING_AXES);
        assertVector(rotating.displayedVelocity(), 3, 0);
        NavigationReadout radial = calculate(21, shipState, target, VelocityRepresentation.TARGET_RADIAL_TANGENTIAL);
        assertVector(radial.displayedVelocity(), 0, 3);
        NavigationReadout surface = calculate(21, shipState, target, VelocityRepresentation.SURFACE_RADIAL_TANGENTIAL);
        assertVector(surface.displayedVelocity(), 0, 7);
        assertEquals(7, surface.tangentialVelocity().orElseThrow(), 1e-12);
        assertVector(surface.universeVelocity(), 2, 3);
        assertVector(surface.targetRelativeInertialVelocity().orElseThrow(), 0, 3);
        assertVector(surface.targetSurfaceRelativeVelocity().orElseThrow(), 0, -7);
        assertEquals(3, surface.inertialTangentialVelocity().orElseThrow(), 1e-12);
        assertEquals(7, surface.surfaceTangentialVelocity().orElseThrow(), 1e-12);
    }

    @Test
    void computesClosestApproachSurfaceIntersectionAndConservativeBrakingWarning() {
        PhysicsSnapshot targetState = physics(0, 0, 0, 0, 0, 0, OptionalDouble.of(2));
        BodyReference target = new BodyReference(new EntityIdentity(30, "Planet"), targetState, 2);
        PhysicsSnapshot shipState = physics(10, 0, -10, 0, 0, 0, OptionalDouble.of(1));
        ShipSnapshot ship = new ShipSnapshot(SnapshotVector.ZERO, false, 2, 4);
        NavigationReadout data = NavigationCalculator.calculate(31, shipState, Optional.of(ship), Optional.of(target), VelocityRepresentation.TARGET_UNIVERSE_AXES);

        assertEquals(10, data.distance().orElseThrow());
        assertEquals(7, data.surfaceClearance().orElseThrow());
        assertEquals(10, data.closingSpeed().orElseThrow());
        assertEquals(0.7, data.timeToSurfaceIntersection().orElseThrow(), 1e-12);
        assertEquals(1, data.timeToClosestApproach().orElseThrow(), 1e-12);
        assertEquals(0, data.closestApproachDistance().orElseThrow(), 1e-12);
        assertEquals(25, data.idealBrakingDistance().orElseThrow(), 1e-12);
        assertTrue(data.brakingWarning());
    }

    @Test
    void turnAndBrakeEstimateIncludesDriftWhileStoppingExistingRotation() {
        PhysicsSnapshot targetState = physics(0, 0, 0, 0, 0, 0, OptionalDouble.of(2));
        BodyReference target = new BodyReference(new EntityIdentity(35, "Planet"), targetState, 2);
        PhysicsSnapshot shipState = physics(100, 0, -10, 0, 0, 1, OptionalDouble.of(1));
        ShipSnapshot ship = new ShipSnapshot(SnapshotVector.ZERO, false, 2, 4);
        NavigationReadout data = NavigationCalculator.calculate(36, shipState, Optional.of(ship), Optional.of(target), VelocityRepresentation.TARGET_UNIVERSE_AXES);

        assertTrue(data.turnAndBrakeDistance().orElseThrow() > data.idealBrakingDistance().orElseThrow());
    }

    @Test
    void handlesSelfReferencesCoincidenceAndMissingActuatorData() {
        PhysicsSnapshot coincident = physics(0, 0, 0, 0, 0, 0, OptionalDouble.empty());
        BodyReference self = new BodyReference(new EntityIdentity(40, "Self"), coincident, 0);
        NavigationReadout same = NavigationCalculator.calculate(40, coincident, Optional.empty(), Optional.of(self), VelocityRepresentation.TARGET_RADIAL_TANGENTIAL);
        assertFalse(same.distance().isPresent());
        assertFalse(same.radialVelocity().isPresent());
        NavigationReadout empty = NavigationCalculator.calculate(40, coincident, Optional.empty(), Optional.empty(), VelocityRepresentation.UNIVERSE);
        assertFalse(empty.closestApproachDistance().isPresent());
        assertFalse(empty.idealBrakingDistance().isPresent());
    }

    private static NavigationReadout calculate(long id, PhysicsSnapshot state, BodyReference target, VelocityRepresentation representation) {
        return NavigationCalculator.calculate(id, state, Optional.empty(), Optional.of(target), representation);
    }

    private static PhysicsSnapshot physics(double x, double y, double vx, double vy, double heading, double angularVelocity, OptionalDouble radius) {
        Quaternion rotation = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(0, 0, heading), rotation);
        return new PhysicsSnapshot(1, 1, new SnapshotVector(x, y, 0), new SnapshotVector(vx, vy, 0), SnapshotVector.ZERO,
                SnapshotVector.ZERO, new SnapshotVector(vx, vy, 0), SnapshotRotation.copyOf(rotation),
                new SnapshotVector(0, 0, angularVelocity), SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO,
                InertiaTensor.diagonal(1, 1, 1), radius);
    }

    private static void assertVector(SnapshotVector actual, double x, double y) {
        assertEquals(x, actual.x(), 1e-12);
        assertEquals(y, actual.y(), 1e-12);
    }
}
