package com.angellight.spacegame.client.inspection;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.navigation.NavigationCalculator;
import com.angellight.spacegame.navigation.NavigationReadout;
import com.angellight.spacegame.navigation.VelocityRepresentation;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Verifies that inspection labels keep inertial and rotating-surface velocity meanings distinct. */
class NavigationTextTest {
    @Test
    void labelsAbsolutePlanetRelativeAndSurfaceRelativeVelocitySeparately() {
        PhysicsSnapshot targetState = physics(10, 0, 2, 0, 0, 1, OptionalDouble.of(2));
        BodyReference target = new BodyReference(new EntityIdentity(20, "Target"), targetState, 2);
        PhysicsSnapshot shipState = physics(20, 0, 2, 3, 0, 0, OptionalDouble.of(1));
        NavigationReadout value = NavigationCalculator.calculate(21, shipState, Optional.empty(), Optional.of(target), VelocityRepresentation.SURFACE_RADIAL_TANGENTIAL);
        String text = NavigationText.format(value);

        assertTrue(text.contains("Universe inertial velocity m/s (X/Y): (+2.00000, +3.00000)"));
        assertTrue(text.contains("Reference-relative inertial velocity m/s (X/Y): (+0.00000, +3.00000)"));
        assertTrue(text.contains("Reference-surface velocity m/s (X/Y): (+0.00000, -7.00000)"));
        assertTrue(text.contains("Surface-relative radial/tangential m/s: +0.00000 / -7.00000"));
    }

    private static PhysicsSnapshot physics(double x, double y, double vx, double vy, double heading, double angularVelocity, OptionalDouble radius) {
        return new PhysicsSnapshot(1, 1, new SnapshotVector(x, y), new SnapshotVector(vx, vy), SnapshotVector.ZERO, SnapshotVector.ZERO, new SnapshotVector(vx, vy), heading, angularVelocity, 0, 0, angularVelocity, 1, radius);
    }
}
