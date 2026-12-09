package com.angellight.spacegame.navigation;

import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Calculates display-relative motion and constant-velocity navigation estimates from immutable snapshots. */
public final class NavigationCalculator {
    private NavigationCalculator() { }

    /**
     * Calculates navigation values without reading mutable simulation objects. A null or self reference is
     * treated as unavailable. Tangential velocity is positive counterclockwise from the outward radial axis.
     *
     * @param observedId persistent entity ID used to detect self-reference
     * @param observed frozen body state to report in the selected display coordinates
     * @param ship optional spacecraft thrust and torque limits for braking estimates
     * @param target optional reference entity from the same publication
     * @param representation coordinate and velocity representation requested by the inspector
     * @return navigation measurements and any defined relative-motion or braking estimates
     */
    public static NavigationReadout calculate(long observedId, PhysicsSnapshot observed, Optional<ShipSnapshot> ship, Optional<BodyReference> target, VelocityRepresentation representation) {
        PhysicsSnapshot reference = target.isPresent() && target.orElseThrow().identity().id() != observedId ? target.orElseThrow().physics() : null;
        SnapshotVector relativePosition = reference == null ? null : subtract(observed.position(), reference.position());
        SnapshotVector inertialRelativeVelocity = reference == null ? null : subtract(observed.velocity(), reference.velocity());
        SnapshotVector surfaceRelativeVelocity = inertialRelativeVelocity;
        if (reference != null) {
            surfaceRelativeVelocity = subtract(inertialRelativeVelocity, new SnapshotVector(-reference.angularVelocity() * relativePosition.y(), reference.angularVelocity() * relativePosition.x()));
        }
        Optional<SnapshotVector> inertialVelocityMeasurement = Optional.ofNullable(inertialRelativeVelocity);
        Optional<SnapshotVector> surfaceVelocityMeasurement = Optional.ofNullable(surfaceRelativeVelocity);
        SnapshotVector displayPosition = representation == VelocityRepresentation.UNIVERSE || reference == null ? observed.position() : relativePosition;
        SnapshotVector displayVelocity = representation == VelocityRepresentation.UNIVERSE || reference == null ? observed.velocity() : inertialRelativeVelocity;
        if (reference != null && representation == VelocityRepresentation.TARGET_ROTATING_AXES) {
            displayPosition = rotate(relativePosition, -reference.heading());
            displayVelocity = rotate(inertialRelativeVelocity, -reference.heading());
        }
        double distance = reference == null ? Double.NaN : Math.hypot(relativePosition.x(), relativePosition.y());
        boolean hasTarget = reference != null && Double.isFinite(distance);
        OptionalDouble range = hasTarget ? OptionalDouble.of(distance) : OptionalDouble.empty();
        OptionalDouble clearance = OptionalDouble.empty();
        OptionalDouble radial = OptionalDouble.empty();
        OptionalDouble tangential = OptionalDouble.empty();
        OptionalDouble inertialRadial = OptionalDouble.empty();
        OptionalDouble inertialTangential = OptionalDouble.empty();
        OptionalDouble surfaceRadial = OptionalDouble.empty();
        OptionalDouble surfaceTangential = OptionalDouble.empty();
        OptionalDouble closing = OptionalDouble.empty();
        OptionalDouble speed = OptionalDouble.empty();
        OptionalDouble timeToClosest = OptionalDouble.empty();
        OptionalDouble closestDistance = OptionalDouble.empty();
        OptionalDouble surfaceTime = OptionalDouble.empty();
        double inertialSpeed = 0;
        if (hasTarget) {
            SnapshotVector measurementVelocity = representation == VelocityRepresentation.SURFACE_RADIAL_TANGENTIAL ? surfaceRelativeVelocity : inertialRelativeVelocity;
            double measurementSpeed = Math.hypot(measurementVelocity.x(), measurementVelocity.y());
            inertialSpeed = Math.hypot(inertialRelativeVelocity.x(), inertialRelativeVelocity.y());
            speed = finite(measurementSpeed);
            if (distance > 0 && Double.isFinite(measurementSpeed)) {
                double radialVelocity = radial(relativePosition, measurementVelocity);
                double tangentialVelocity = tangential(relativePosition, measurementVelocity);
                radial = finite(radialVelocity);
                tangential = finite(tangentialVelocity);
                closing = finite(-radialVelocity);
                inertialRadial = finite(radial(relativePosition, inertialRelativeVelocity));
                inertialTangential = finite(tangential(relativePosition, inertialRelativeVelocity));
                surfaceRadial = finite(radial(relativePosition, surfaceRelativeVelocity));
                surfaceTangential = finite(tangential(relativePosition, surfaceRelativeVelocity));
                if (representation == VelocityRepresentation.TARGET_RADIAL_TANGENTIAL || representation == VelocityRepresentation.SURFACE_RADIAL_TANGENTIAL) {
                    displayVelocity = new SnapshotVector(radialVelocity, tangentialVelocity);
                }
            }
            double radius = target.orElseThrow().surfaceRadius() + observed.collisionRadius().orElse(0);
            if (radius > 0 && Double.isFinite(radius)) {
                clearance = finite(distance - radius);
                surfaceTime = timeToCircle(relativePosition, inertialRelativeVelocity, radius);
            }
            double speedSquared = inertialRelativeVelocity.x() * inertialRelativeVelocity.x() + inertialRelativeVelocity.y() * inertialRelativeVelocity.y();
            if (speedSquared > 0 && Double.isFinite(speedSquared)) {
                double time = Math.max(0, -(relativePosition.x() * inertialRelativeVelocity.x() + relativePosition.y() * inertialRelativeVelocity.y()) / speedSquared);
                timeToClosest = finite(time);
                closestDistance = finite(Math.hypot(relativePosition.x() + inertialRelativeVelocity.x() * time, relativePosition.y() + inertialRelativeVelocity.y() * time));
            }
        }

        OptionalDouble idealDistance = OptionalDouble.empty();
        OptionalDouble idealTime = OptionalDouble.empty();
        OptionalDouble turnDistance = OptionalDouble.empty();
        double velocityLength = inertialSpeed;
        boolean warning = false;
        if (hasTarget && ship.isPresent() && speed.isPresent() && observed.mass() > 0) {
            ShipSnapshot controls = ship.orElseThrow();
            double acceleration = controls.maximumThrust() / observed.mass();
            if (acceleration > 0 && Double.isFinite(acceleration)) {
                double value = velocityLength * velocityLength / (2 * acceleration);
                idealDistance = finite(value);
                idealTime = finite(velocityLength / acceleration);
                double brakeHeading = Math.atan2(-inertialRelativeVelocity.y(), -inertialRelativeVelocity.x());
                double signedAngle = Math.atan2(Math.sin(brakeHeading - observed.heading()), Math.cos(brakeHeading - observed.heading()));
                double angularAcceleration = controls.maximumTorque() / observed.momentOfInertia();
                double turnTime = estimateTurnTime(signedAngle, observed.angularVelocity(), angularAcceleration);
                double turnBrake = velocityLength * turnTime + value;
                turnDistance = finite(turnBrake);
                warning = closing.isPresent() && closing.getAsDouble() > 0 && clearance.isPresent() && turnDistance.isPresent() && clearance.getAsDouble() > 0 && turnBrake >= clearance.getAsDouble();
            }
        }
        SnapshotVector shownPosition = hasTarget && representation != VelocityRepresentation.UNIVERSE ? relativePosition : observed.position();
        return new NavigationReadout(shownPosition, displayVelocity, observed.velocity(), inertialVelocityMeasurement, surfaceVelocityMeasurement, inertialRadial, inertialTangential, surfaceRadial, surfaceTangential, range, clearance, speed, radial, closing, tangential, timeToClosest, closestDistance, surfaceTime, idealDistance, idealTime, turnDistance, warning);
    }

    /** Estimates a rest-to-rest turn using the available angular acceleration and signed heading error. */
    private static double estimateTurnTime(double signedRequestedAngle, double angularVelocity, double angularAcceleration) {
        if (!(angularAcceleration > 0) || !Double.isFinite(angularAcceleration)) {
            return Double.POSITIVE_INFINITY;
        }
        double stoppingTime = Math.abs(angularVelocity) / angularAcceleration;
        double stoppingDrift = angularVelocity * Math.abs(angularVelocity) / (2 * angularAcceleration);
        double residualAngle = Math.abs(Math.atan2(Math.sin(signedRequestedAngle - stoppingDrift), Math.cos(signedRequestedAngle - stoppingDrift)));
        return stoppingTime + 2 * Math.sqrt(residualAngle / angularAcceleration);
    }

    /** Solves the linear radial crossing estimate for a requested circular-distance threshold. */
    private static OptionalDouble timeToCircle(SnapshotVector position, SnapshotVector velocity, double radius) {
        double a = velocity.x() * velocity.x() + velocity.y() * velocity.y();
        if (a == 0) {
            return OptionalDouble.empty();
        }
        double b = 2 * (position.x() * velocity.x() + position.y() * velocity.y());
        double c = position.x() * position.x() + position.y() * position.y() - radius * radius;
        if (c <= 0) {
            return OptionalDouble.of(0);
        }
        double discriminant = b * b - 4 * a * c;
        if (discriminant < 0 || !Double.isFinite(discriminant)) {
            return OptionalDouble.empty();
        }
        double root = Math.sqrt(discriminant);
        double first = (-b - root) / (2 * a);
        double second = (-b + root) / (2 * a);
        double time = first >= 0 ? first : second >= 0 ? second : Double.NaN;
        return finite(time);
    }

    /** Returns the relative snapshot vector used by the navigation estimates. */
    private static SnapshotVector subtract(SnapshotVector a, SnapshotVector b) { return new SnapshotVector(a.x() - b.x(), a.y() - b.y()); }

    /** Resolves velocity along the radial direction, returning zero for a degenerate position. */
    private static double radial(SnapshotVector position, SnapshotVector velocity) {
        double distance = Math.hypot(position.x(), position.y());
        return distance == 0 ? Double.NaN : (position.x() * velocity.x() + position.y() * velocity.y()) / distance;
    }

    /** Resolves signed planar tangential velocity relative to the supplied position. */
    private static double tangential(SnapshotVector position, SnapshotVector velocity) {
        double distance = Math.hypot(position.x(), position.y());
        return distance == 0 ? Double.NaN : (position.x() * velocity.y() - position.y() * velocity.x()) / distance;
    }

    /** Rotates a navigation vector while keeping calculations in double precision. */
    private static SnapshotVector rotate(SnapshotVector vector, double angle) {
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new SnapshotVector(vector.x() * cosine - vector.y() * sine, vector.x() * sine + vector.y() * cosine);
    }

    /** Converts only finite estimates into present values for the readout. */
    private static OptionalDouble finite(double value) { return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty(); }
}
