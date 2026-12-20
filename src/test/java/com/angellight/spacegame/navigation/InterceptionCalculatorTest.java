package com.angellight.spacegame.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.snapshot.SnapshotVector;

class InterceptionCalculatorTest {
    @Test
    void calculatesInterceptVelocityAndSeparateRendezvousDeltaV() {
        var intercept = InterceptionCalculator.calculate(new SnapshotVector(0, 0, 0), new SnapshotVector(0, 0, 0), new SnapshotVector(10, 0, 0), new SnapshotVector(1, 0, 0), 5, 2, false).orElseThrow();
        assertEquals(15, intercept.predictedTargetPosition().x());
        assertEquals(3, intercept.requiredArrivalVelocity().x());
        assertEquals(3, intercept.requiredInitialDeltaVelocity().x());
        assertEquals(1.5, intercept.minimumThrustTime().orElseThrow());
        assertTrue(intercept.feasibleWithinWindow());

        var rendezvous = InterceptionCalculator.calculate(new SnapshotVector(0, 0, 0), new SnapshotVector(0, 0, 0), new SnapshotVector(10, 0, 0), new SnapshotVector(1, 0, 0), 5, 2, true).orElseThrow();
        assertEquals(-2, rendezvous.arrivalDeltaVelocity().x());
        assertEquals(2.5, rendezvous.minimumThrustTime().orElseThrow());
    }

    @Test
    void rejectsUndefinedInputsAndReportsUnreachableRequests() {
        assertFalse(InterceptionCalculator.calculate(new SnapshotVector(0, 0, 0), new SnapshotVector(0, 0, 0), new SnapshotVector(1, 0, 0), new SnapshotVector(0, 0, 0), 0, 1, false).isPresent());
        var solution = InterceptionCalculator.calculate(new SnapshotVector(0, 0, 0), new SnapshotVector(0, 0, 0), new SnapshotVector(100, 0, 0), new SnapshotVector(0, 0, 0), 1, 0.1, false).orElseThrow();
        assertFalse(solution.feasibleWithinWindow());
        assertTrue(solution.minimumThrustTime().isPresent());
    }

    @Test
    void rejectsFiniteInputsWhosePredictedPositionOverflows() {
        assertFalse(InterceptionCalculator.calculate(new SnapshotVector(-1e308, 0, 0), SnapshotVector.ZERO, new SnapshotVector(1e308, 0, 0), SnapshotVector.ZERO, 1, 1, false).isPresent());
    }
}
