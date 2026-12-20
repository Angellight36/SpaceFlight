package com.angellight.spacegame.orbit;

import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.physics.Constants;

/** Reusable instantaneous two-body calculations; no entity access, integration, collision solving or world mutation. */
public final class OrbitalCalculator {
    private static final double ENERGY_TOLERANCE = 64 * Math.ulp(1d);
    private static final double CIRCULAR_TOLERANCE = 1e-10;
    private static final double RADIAL_TOLERANCE = 1e-12;

    private OrbitalCalculator() {
    }

    /**
     * Derives the pair's relative state and geometric surface clearance in a frozen frame.
     *
     * @param body observed body physics from the same publication as the reference
     * @param reference frozen primary state defining origin, motion and axes
     * @return instantaneous conic and surface separation for the pair
     */
    public static OrbitSnapshot calculate(PhysicsSnapshot body, BodyReference reference) {
        PhysicsSnapshot primary = reference.physics();
        SnapshotVector position = primary.orientation().inverseRotate(body.position().subtract(primary.position()));
        // Orbital elements use the inertial velocity difference; rotating-frame
        // surface velocity remains available separately for landing inspection.
        SnapshotVector velocity = primary.orientation().inverseRotate(body.velocity().subtract(primary.velocity()));
        double clearance = body.surfaceRadius().orElse(0) + reference.surfaceRadius();
        OptionalDouble separation = surfaceSeparation(body, reference, position);
        double mu = Constants.GravitationalConstant * (body.gravitationalMass() / body.mass()) * primary.gravitationalMass() + Constants.GravitationalConstant * (primary.gravitationalMass() / primary.mass()) * body.gravitationalMass();
        OrbitPrediction prediction = calculate(position, velocity, mu, clearance);
        OptionalDouble energy = OptionalDouble.empty();
        if (prediction.elements().isPresent()) {
            double smallerMass = Math.min(body.mass(), primary.mass());
            double largerMass = Math.max(body.mass(), primary.mass());
            double reducedMass = smallerMass / (1 + smallerMass / largerMass);
            energy = finite(reducedMass * prediction.elements().get().specificEnergy());
        }
        return new OrbitSnapshot(reference, separation, energy, prediction);
    }

    /** Computes signed geometric surface clearance from captured celestial radii. */
    private static OptionalDouble surfaceSeparation(PhysicsSnapshot body, BodyReference reference, SnapshotVector relative) {
        if (body.surfaceRadius().isEmpty() || reference.surfaceRadius() <= 0 || !relative.isFinite()) {
            return OptionalDouble.empty();
        }
        return finite(relative.length() - (body.surfaceRadius().getAsDouble() + reference.surfaceRadius()));
    }

    public static OrbitPrediction calculate(SnapshotVector position, SnapshotVector velocity, double mu, double clearanceRadius) {
        if (!position.isFinite() || !velocity.isFinite() || !Double.isFinite(mu) || !Double.isFinite(clearanceRadius) || clearanceRadius < 0)
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        double radius = position.length();
        if (!(radius > 0) || !Double.isFinite(radius)) return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        if (mu < 0) return unavailable(OrbitType.UNSUPPORTED, TrajectoryClass.UNSUPPORTED, position, velocity, mu, clearanceRadius);
        if (mu == 0) {
            double speedSquared = velocity.dot(velocity);
            double time = speedSquared > 0 ? Math.max(0, -position.dot(velocity) / speedSquared) : 0;
            double closest = position.subtract(velocity.scale(-time)).length();
            TrajectoryClass classification = closest <= clearanceRadius ? TrajectoryClass.SURFACE_INTERSECTING : TrajectoryClass.INERTIAL;
            return unavailable(OrbitType.INERTIAL, classification, position, velocity, mu, clearanceRadius);
        }
        double circularSpeed = Math.sqrt(mu / radius);
        if (!(circularSpeed > 0) || !Double.isFinite(circularSpeed)) return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        SnapshotVector radial = position.scale(1 / radius);
        SnapshotVector scaledVelocity = velocity.scale(1 / circularSpeed);
        double radialSpeed = radial.dot(scaledVelocity);
        SnapshotVector angular = radial.cross(scaledVelocity);
        double transverseSquared = angular.dot(angular);
        double energyScale = 0.5 * scaledVelocity.dot(scaledVelocity) - 1;
        SnapshotVector eccentricityVector = radial.scale(scaledVelocity.dot(scaledVelocity) - 1).subtract(scaledVelocity.scale(radialSpeed));
        double eccentricity = eccentricityVector.length();
        double p = radius * transverseSquared;
        double h = radius * circularSpeed * Math.sqrt(transverseSquared);
        double energy = energyScale * circularSpeed * circularSpeed;
        if (!eccentricityVector.isFinite() || !Double.isFinite(eccentricity) || !Double.isFinite(p) || !Double.isFinite(h) || !Double.isFinite(energy))
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        boolean radialOrbit = Math.sqrt(transverseSquared) <= RADIAL_TOLERANCE * Math.max(1, scaledVelocity.length());
        boolean parabolic = Math.abs(energyScale) <= ENERGY_TOLERANCE * Math.max(1, scaledVelocity.dot(scaledVelocity));
        boolean bound = energyScale < 0 && !parabolic;
        OrbitType type = radialOrbit ? OrbitType.RADIAL : parabolic ? OrbitType.PARABOLIC : energyScale > 0 ? OrbitType.HYPERBOLIC : eccentricity <= CIRCULAR_TOLERANCE ? OrbitType.CIRCULAR : OrbitType.ELLIPTIC;
        if (parabolic && !radialOrbit && eccentricity > 0) {
            energy = 0;
            eccentricityVector = eccentricityVector.scale(1 / eccentricity);
            eccentricity = 1;
        }
        SnapshotVector direction = eccentricity > CIRCULAR_TOLERANCE ? eccentricityVector.scale(1 / eccentricity) : radial;
        OptionalDouble a = parabolic ? OptionalDouble.empty() : finite(-radius / (2 * energyScale));
        double periapsis = radialOrbit ? 0 : p / (1 + eccentricity);
        OptionalDouble apoapsis = bound && a.isPresent() ? finite(2 * a.getAsDouble() - periapsis) : OptionalDouble.empty();
        OptionalDouble apoapsisAltitude = apoapsis.isPresent() ? finite(apoapsis.getAsDouble() - clearanceRadius) : OptionalDouble.empty();
        double periapsisAltitude = periapsis - clearanceRadius;
        if (!Double.isFinite(periapsis) || !Double.isFinite(periapsisAltitude)) return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        double minimum = bound || radialSpeed < 0 ? periapsis : radius;
        TrajectoryClass classification = minimum <= clearanceRadius ? TrajectoryClass.SURFACE_INTERSECTING : bound ? TrajectoryClass.BOUND : TrajectoryClass.ESCAPE;
        OrbitalElements elements = new OrbitalElements(energy, eccentricityVector, eccentricity, p, a, periapsis, apoapsis, periapsisAltitude, apoapsisAltitude, h, direction, bound);
        return new OrbitPrediction(type, classification, position, velocity, OptionalDouble.of(mu), clearanceRadius, Optional.of(elements));
    }

    private static OrbitPrediction unavailable(OrbitType type, TrajectoryClass classification, SnapshotVector position, SnapshotVector velocity, double mu, double radius) {
        return new OrbitPrediction(type, classification, position, velocity, finite(mu), Double.isFinite(radius) && radius >= 0 ? radius : 0, Optional.empty());
    }

    /** Represents only finite derived quantities in the orbital snapshot. */
    private static OptionalDouble finite(double value) {
        return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }
}
