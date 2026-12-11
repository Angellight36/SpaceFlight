package com.angellight.spacegame.orbit;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.ColliderGeometrySnapshot;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.ConvexContact;
import com.angellight.spacegame.physics.ReferenceFrame;

/** Reusable instantaneous two-body calculations; no entity access, integration, collision solving or world mutation. */
public final class OrbitalCalculator {
    private static final double ENERGY_TOLERANCE = 64 * Math.ulp(1d);
    private static final double CIRCULAR_TOLERANCE = 1e-10;
    private static final double RADIAL_TOLERANCE = 1e-12;

    private OrbitalCalculator() {
    }

    /**
     * Derives the pair's relative state in a frozen frame, using only captured mass contracts.
     *
     * @param body observed body physics from the same publication as the reference
     * @param reference frozen primary state defining origin, motion and axes
     * @return instantaneous conic and bounds-based separation for the pair
     */
    public static OrbitSnapshot calculate(PhysicsSnapshot body, BodyReference reference) {
        return calculate(body, Optional.empty(), reference);
    }

    /**
     * Uses collider support for current separation while keeping the orbital trajectory clearance conservative.
     *
     * @param body observed body physics from the same publication as the reference
     * @param collider observed body's local collider geometry, when available for the current gap
     * @param reference frozen primary state defining origin, motion and axes
     * @return instantaneous conic and current collider gap when the shapes support it
     */
    public static OrbitSnapshot calculate(PhysicsSnapshot body, Optional<ColliderGeometrySnapshot> collider, BodyReference reference) {
        PhysicsSnapshot primary = reference.physics();
        ReferenceFrame.State frame = ReferenceFrame.capture(primary);
        SnapshotVector position = frame.getPos(body);
        // Orbital elements use the inertial velocity difference; rotating-frame
        // surface velocity remains available separately for landing inspection.
        SnapshotVector velocity = frame.getInertialRelativeVelocity(body);
        double clearance = body.collisionRadius().orElse(0) + reference.surfaceRadius();
        OptionalDouble separation = surfaceSeparation(body, collider, reference, position);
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

    /** Computes signed surface clearance from captured shapes, falling back to enclosing radii. */
    private static OptionalDouble surfaceSeparation(PhysicsSnapshot body, Optional<ColliderGeometrySnapshot> collider, BodyReference reference, SnapshotVector relative) {
        PhysicsSnapshot primary = reference.physics();
        if (body.collisionRadius().isEmpty() || primary.collisionRadius().isEmpty()) {
            return OptionalDouble.empty();
        }
        if (collider.isEmpty() && reference.colliderGeometry().isEmpty()) {
            return finite(relative.length() - (body.collisionRadius().getAsDouble() + reference.surfaceRadius()));
        }
        if (!relative.isFinite()) {
            return OptionalDouble.empty();
        }

        ColliderGeometrySnapshot first = shape(body, collider);
        ColliderGeometrySnapshot second = shape(primary, reference.colliderGeometry());
        Point firstOffset = first.centerOfMass().rotate(new Angle2D(body.heading()));
        Point secondOffset = second.centerOfMass().rotate(new Angle2D(primary.heading()));
        return finite(ConvexContact.separation(first.geometry(), body.heading(), relative.x() - firstOffset.x(), relative.y() - firstOffset.y(), second.geometry(), primary.heading(), -secondOffset.x(), -secondOffset.y()));
    }

    /** Uses captured collider geometry or constructs a circle from the published collision radius. */
    private static ColliderGeometrySnapshot shape(PhysicsSnapshot body, Optional<ColliderGeometrySnapshot> collider) {
        if (collider.isPresent()) {
            return collider.orElseThrow();
        }
        return new ColliderGeometrySnapshot(new Circle(body.collisionRadius().orElseThrow()), Point.ORIGIN);
    }

    /**
     * Uses relative state and attractive relative-acceleration parameter mu (m³/s²).
     * Clearance radius includes both colliders. Zero mu gives inertial motion;
     * negative mu is explicitly unsupported. Invalid/singular/numerically
     * unrepresentable inputs yield unavailable elements, never infinite apsides.
     *
     * @param position inertial relative position in the chosen common axes, in meters
     * @param velocity inertial relative velocity in those same axes, in m/s
     * @param mu relative gravitational acceleration parameter in m³/s²
     * @param clearanceRadius combined bounding radius in meters used to classify surface intersections
     * @return conic and disposition, or a classified result with no orbital elements for unsupported state
     */
    public static OrbitPrediction calculate(SnapshotVector position, SnapshotVector velocity, double mu, double clearanceRadius) {
        if (!position.isFinite() || !velocity.isFinite() || !Double.isFinite(mu) || !Double.isFinite(clearanceRadius) || clearanceRadius < 0) {
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        }
        double radius = position.length();
        if (!Double.isFinite(radius) || radius == 0) {
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        }
        if (mu < 0) {
            return unavailable(OrbitType.UNSUPPORTED, TrajectoryClass.UNSUPPORTED, position, velocity, mu, clearanceRadius);
        }
        if (mu == 0) {
            double speed = velocity.length();
            double closest = radius;
            if (speed > 0 && Double.isFinite(speed)) {
                double vx = velocity.x() / speed;
                double vy = velocity.y() / speed;
                double projection = Math.fma(position.x(), vx, position.y() * vy);
                if (projection < 0) {
                    closest = Math.abs(Math.fma(position.x(), vy, -position.y() * vx));
                }
            }
            TrajectoryClass disposition = closest <= clearanceRadius ? TrajectoryClass.SURFACE_INTERSECTING : TrajectoryClass.INERTIAL;
            return unavailable(OrbitType.INERTIAL, disposition, position, velocity, mu, clearanceRadius);
        }

        double circularSpeedSquared = mu / radius;
        double circularSpeed = Math.sqrt(circularSpeedSquared);
        if (!Double.isFinite(circularSpeed) || circularSpeed == 0) {
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        }
        double rx = position.x() / radius;
        double ry = position.y() / radius;
        double vr = Math.fma(velocity.x(), rx, velocity.y() * ry);
        double vt = Math.fma(-velocity.x(), ry, velocity.y() * rx);
        double ur = vr / circularSpeed;
        double ut = vt / circularSpeed;
        double tangentialSquared = ut * ut;
        double energyScale = Math.fma(0.5, Math.fma(ur, ur, tangentialSquared), -1);
        double radialE = Math.fma(ut, ut, -1);
        double tangentE = -ur * ut;
        SnapshotVector eVector = new SnapshotVector(Math.fma(radialE, rx, -tangentE * ry), Math.fma(radialE, ry, tangentE * rx));
        double eccentricity = eVector.length();
        double p = radius * tangentialSquared;
        double h = radius * vt;
        double energy = energyScale * circularSpeedSquared;
        if (!eVector.isFinite() || !Double.isFinite(eccentricity) || !Double.isFinite(p) || !Double.isFinite(h) || !Double.isFinite(energy)) {
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        }

        boolean radial = Math.abs(vt) <= RADIAL_TOLERANCE * Math.max(circularSpeed, velocity.length());
        boolean parabolic = Math.abs(energyScale) <= ENERGY_TOLERANCE * Math.max(1, ur * ur + tangentialSquared);
        boolean bound = energyScale < 0 && !parabolic;
        OrbitType type = radial ? OrbitType.RADIAL : parabolic ? OrbitType.PARABOLIC : energyScale > 0 ? OrbitType.HYPERBOLIC : eccentricity <= CIRCULAR_TOLERANCE ? OrbitType.CIRCULAR : OrbitType.ELLIPTIC;
        if (parabolic && !radial) {
            // Normalize only roundoff-sized energy around escape speed.
            energy = 0;
            if (eccentricity > 0) {
                eVector = new SnapshotVector(eVector.x() / eccentricity, eVector.y() / eccentricity);
            }
            eccentricity = 1;
        }
        SnapshotVector direction = eccentricity > CIRCULAR_TOLERANCE ? new SnapshotVector(eVector.x() / eccentricity, eVector.y() / eccentricity) : new SnapshotVector(rx, ry);
        OptionalDouble a = parabolic ? OptionalDouble.empty() : finite(-radius / (2 * energyScale));
        double periapsis = radial ? 0 : p / (1 + eccentricity);
        OptionalDouble apoapsis = bound && a.isPresent() ? finite(2 * a.getAsDouble() - periapsis) : OptionalDouble.empty();
        OptionalDouble apoapsisAltitude = apoapsis.isPresent() ? finite(apoapsis.getAsDouble() - clearanceRadius) : OptionalDouble.empty();
        double periapsisAltitude = periapsis - clearanceRadius;
        if (!Double.isFinite(periapsis) || !Double.isFinite(periapsisAltitude)) {
            return unavailable(OrbitType.DEGENERATE, TrajectoryClass.DEGENERATE, position, velocity, mu, clearanceRadius);
        }
        // An outbound escape's periapsis can be behind it; do not predict a future impact from that past crossing.
        double futureMinimumRadius = bound || vr < 0 ? periapsis : radius;
        TrajectoryClass disposition = futureMinimumRadius <= clearanceRadius ? TrajectoryClass.SURFACE_INTERSECTING : bound ? TrajectoryClass.BOUND : TrajectoryClass.ESCAPE;
        OrbitalElements elements = new OrbitalElements(energy, eVector, eccentricity, p, a, periapsis, apoapsis, periapsisAltitude, apoapsisAltitude, h, direction, bound);
        return new OrbitPrediction(type, disposition, position, velocity, OptionalDouble.of(mu), clearanceRadius, Optional.of(elements));
    }

    /** Creates a prediction with preserved inputs but no derived elements for invalid or unsupported states. */
    private static OrbitPrediction unavailable(OrbitType type, TrajectoryClass classification, SnapshotVector position, SnapshotVector velocity, double mu, double radius) {
        return new OrbitPrediction(type, classification, position, velocity, finite(mu), Double.isFinite(radius) && radius >= 0 ? radius : 0, Optional.empty());
    }

    /** Represents only finite derived quantities in the orbital snapshot. */
    private static OptionalDouble finite(double value) {
        return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }
}
