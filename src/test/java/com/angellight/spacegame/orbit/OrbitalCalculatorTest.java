package com.angellight.spacegame.orbit;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.snapshot.SnapshotVector;

class OrbitalCalculatorTest {
    @Test
    void circularAndNearlyCircularStatesHaveStableFiniteElementsAtEveryHeading() {
        for (double angle : new double[] {0, 0.5, 1.7, 3, 4.9}) {
            for (double eccentricity : new double[] {0, 1e-12, 1e-9, 1e-6}) {
                SnapshotVector r = rotate(10, 0, angle);
                SnapshotVector v = rotate(0, Math.sqrt(10 * (1 + eccentricity)), angle);
                OrbitPrediction prediction = OrbitalCalculator.calculate(r, v, 100, 1);
                OrbitalElements e = prediction.elements().orElseThrow();
                assertEquals(eccentricity, e.eccentricity(), 2e-15);
                assertEquals(10, e.periapsis(), 1e-12);
                assertEquals(10 * (1 + eccentricity) / (1 - eccentricity), e.apoapsis().orElseThrow(), 1e-11);
                assertEquals(TrajectoryClass.BOUND, prediction.classification());
                assertEquals(eccentricity <= 1e-10 ? OrbitType.CIRCULAR : OrbitType.ELLIPTIC, prediction.type());
                assertTrue(e.eccentricityVector().isFinite());
                assertTrue(e.periapsisDirection().isFinite());
            }
        }
    }

    @Test
    void knownEllipticOrbitMatchesEnergyApsidesAndRetrogradeMotion() {
        for (double sign : new double[] {-1, 1}) {
            OrbitPrediction prediction = calculate(0, sign * Math.sqrt(15), 2);
            OrbitalElements e = prediction.elements().orElseThrow();
            assertEquals(OrbitType.ELLIPTIC, prediction.type());
            assertEquals(-2.5, e.specificEnergy(), 1e-14);
            assertEquals(20, e.semiMajorAxis().orElseThrow(), 1e-12);
            assertEquals(0.5, e.eccentricity(), 1e-14);
            assertEquals(15, e.semiLatusRectum(), 1e-12);
            assertEquals(10, e.periapsis(), 1e-12);
            assertEquals(30, e.apoapsis().orElseThrow(), 1e-12);
            assertEquals(8, e.periapsisAltitude(), 1e-12);
            assertEquals(28, e.apoapsisAltitude().orElseThrow(), 1e-12);
            assertEquals(10 * Math.sqrt(15), e.angularMomentum(), 1e-12);
        }
    }

    @Test
    void eccentricityVectorAndEnergyRemainCorrectAwayFromAnApsis() {
        double anomaly = Math.PI / 3;
        double radius = 15 / (1 + 0.5 * Math.cos(anomaly));
        for (double rotation : new double[] {0, 0.9, 3.2}) {
            SnapshotVector position = rotate(radius * Math.cos(anomaly), radius * Math.sin(anomaly), rotation);
            SnapshotVector velocity = rotate(-Math.sqrt(100d / 15) * Math.sin(anomaly), Math.sqrt(100d / 15) * (0.5 + Math.cos(anomaly)), rotation);
            OrbitalElements e = OrbitalCalculator.calculate(position, velocity, 100, 1).elements().orElseThrow();
            assertEquals(0.5 * Math.cos(rotation), e.eccentricityVector().x(), 1e-14);
            assertEquals(0.5 * Math.sin(rotation), e.eccentricityVector().y(), 1e-14);
            assertEquals(-2.5, e.specificEnergy(), 1e-14);
            assertEquals(10, e.periapsis(), 1e-12);
            assertEquals(30, e.apoapsis().orElseThrow(), 1e-12);
        }
    }

    @Test
    void parabolicAndHyperbolicEscapesNeverInventInfiniteApoapsides() {
        OrbitPrediction parabola = calculate(0, Math.sqrt(20), 1);
        assertEquals(OrbitType.PARABOLIC, parabola.type());
        OrbitalElements p = parabola.elements().orElseThrow();
        assertEquals(0, p.specificEnergy());
        assertEquals(1, p.eccentricity());
        assertTrue(p.apoapsis().isEmpty());
        assertTrue(p.semiMajorAxis().isEmpty());
        OrbitPrediction hyperbola = calculate(0, 5, 1);
        OrbitalElements h = hyperbola.elements().orElseThrow();
        assertEquals(OrbitType.HYPERBOLIC, hyperbola.type());
        assertEquals(TrajectoryClass.ESCAPE, hyperbola.classification());
        assertEquals(2.5, h.specificEnergy(), 1e-14);
        assertEquals(1.5, h.eccentricity(), 1e-14);
        assertEquals(-20, h.semiMajorAxis().orElseThrow(), 1e-12);
        assertEquals(10, h.periapsis(), 1e-12);
        assertTrue(h.apoapsis().isEmpty());
    }

    @Test
    void collisionClearanceIncludesEntityRadiusAndOnlyPredictsFutureEscapeImpacts() {
        assertEquals(TrajectoryClass.SURFACE_INTERSECTING, calculate(0, Math.sqrt(15), 10.1).classification());
        assertEquals(TrajectoryClass.BOUND, calculate(0, Math.sqrt(15), 9.9).classification());
        OrbitPrediction incoming = calculate(-5, 1, 2);
        OrbitPrediction outgoing = calculate(5, 1, 2);
        assertTrue(incoming.elements().orElseThrow().periapsis() < 2);
        assertEquals(TrajectoryClass.SURFACE_INTERSECTING, incoming.classification());
        assertEquals(TrajectoryClass.ESCAPE, outgoing.classification());
    }

    @Test
    void radialRestAndEscapeHaveExplicitClassificationAndFiniteTurningPoint() {
        OrbitPrediction rest = calculate(0, 0, 1);
        assertEquals(OrbitType.RADIAL, rest.type());
        assertEquals(TrajectoryClass.SURFACE_INTERSECTING, rest.classification());
        assertEquals(0, rest.elements().orElseThrow().periapsis());
        assertEquals(10, rest.elements().orElseThrow().apoapsis().orElseThrow());
        assertEquals(TrajectoryClass.ESCAPE, calculate(5, 0, 1).classification());
        assertEquals(TrajectoryClass.SURFACE_INTERSECTING, calculate(-5, 0, 1).classification());
    }

    @Test
    void zeroGravityUsesFutureLinearClosestApproachAndNegativeGravityIsUnsupported() {
        OrbitPrediction incoming = OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), new SnapshotVector(-1, 0.05, 0), 0, 1);
        assertEquals(OrbitType.INERTIAL, incoming.type());
        assertEquals(TrajectoryClass.SURFACE_INTERSECTING, incoming.classification());
        assertTrue(incoming.elements().isEmpty());
        assertEquals(TrajectoryClass.INERTIAL, OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), new SnapshotVector(1, 0, 0), 0, 1).classification());
        assertEquals(OrbitType.UNSUPPORTED, OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), SnapshotVector.ZERO, -100, 1).type());
    }

    @Test
    void singularAndUnrepresentableStatesAreUnavailableRatherThanNaNElements() {
        for (SnapshotVector r : new SnapshotVector[] {SnapshotVector.ZERO, new SnapshotVector(Double.NaN, 1, 0), new SnapshotVector(Double.MAX_VALUE, Double.MAX_VALUE, 0)}) {
            OrbitPrediction prediction = OrbitalCalculator.calculate(r, SnapshotVector.ZERO, 100, 1);
            assertEquals(OrbitType.DEGENERATE, prediction.type());
            assertTrue(prediction.elements().isEmpty());
        }
        assertTrue(OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), new SnapshotVector(Double.MAX_VALUE, 1, 0), 100, 1).elements().isEmpty());
        assertTrue(OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), SnapshotVector.ZERO, Double.NaN, 1).gravitationalParameter().isEmpty());
        assertTrue(OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), SnapshotVector.ZERO, 100, -1).elements().isEmpty());
    }

    private static OrbitPrediction calculate(double radial, double tangential, double clearance) {
        return OrbitalCalculator.calculate(new SnapshotVector(10, 0, 0), new SnapshotVector(radial, tangential, 0), 100, clearance);
    }

    private static SnapshotVector rotate(double x, double y, double angle) {
        return new SnapshotVector(x * Math.cos(angle) - y * Math.sin(angle), x * Math.sin(angle) + y * Math.cos(angle), 0);
    }
}
