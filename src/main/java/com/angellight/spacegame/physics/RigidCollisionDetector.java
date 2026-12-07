package com.angellight.spacegame.physics;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;

/** Read-only swept queries against undeformed collider geometry and prepared inertial trajectories. */
public final class RigidCollisionDetector {
    private static final int MAX_ITERATIONS = 200000;
    private static final double RELATIVE_DISTANCE_TOLERANCE = 1e-9;
    private static final double NORMAL_SPEED_TOLERANCE = 1e-9;

    /** Describes the contact at the beginning of the query or at the first predicted impact. */
    public enum Kind { OVERLAPPING, APPROACHING, TOUCHING, SEPARATING }

    /** The contact point and A-to-B unit normal use universe axes; time is in seconds. */
    public record Contact(PhysicalBody a, PhysicalBody b, double time, double normalX, double normalY, double pointX, double pointY, double separation, double normalSpeed, Kind kind) { }

    /** Signals that a conservative swept query could not progress within its finite search budget. */
    public static final class SearchLimitException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        private SearchLimitException(String message) {
            super(message);
        }
    }

    /**
     * Finds the earliest reported contact among distinct registered bodies. Equal-time contacts
     * retain registry order. Failed or absent colliders are skipped. Each body's trajectory is
     * captured once from its current prepared forces; neither bodies nor the registry are changed.
     */
    public Optional<Contact> earliest(PhysicsRegistry registry, double duration) {
        return findEarliest(registry, duration, false, Set.of());
    }

    /**
     * Finds the earliest closing impact suitable for one-shot normal response. Initial
     * overlaps, touching or separating contacts are excluded so they cannot hide a later
     * actionable pair in the registry.
     */
    public Optional<Contact> earliestImpact(PhysicsRegistry registry, double duration) {
        return earliestImpact(registry, duration, Set.of());
    }

    /** Skips pairs temporarily rejected by a caller while preserving registry pair order. */
    Optional<Contact> earliestImpact(PhysicsRegistry registry, double duration, Set<BodyPair> ignoredPairs) {
        return findEarliest(registry, duration, true, ignoredPairs);
    }

    /** Captures each eligible trajectory once and selects the requested kind of contact. */
    private Optional<Contact> findEarliest(PhysicsRegistry registry, double duration, boolean impactsOnly, Set<BodyPair> ignoredPairs) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(ignoredPairs, "ignoredPairs");
        requireDuration(duration);
        int count = registry.bodies.size();
        MotionTrajectory[] trajectories = new MotionTrajectory[count];
        for (int i = 0; i < count; i++) {
            PhysicalBody body = registry.bodies.get(i);
            if (active(body)) {
                trajectories[i] = MotionTrajectory.capture(body);
            }
        }
        Contact earliest = null;
        for (int i = 0; i < count; i++) {
            if (trajectories[i] == null) {
                continue;
            }
            for (int j = i + 1; j < count; j++) {
                if (trajectories[j] == null) {
                    continue;
                }
                if (impactsOnly && ignoredPairs.contains(new BodyPair(registry.bodies.get(i), registry.bodies.get(j)))) {
                    continue;
                }
                double limit = earliest == null ? duration : earliest.time();
                Contact contact = search(registry.bodies.get(i), trajectories[i], registry.bodies.get(j), trajectories[j], limit);
                if (contact != null && (!impactsOnly || contact.kind() == Kind.APPROACHING) && (earliest == null || contact.time() < earliest.time())) {
                    earliest = contact;
                }
            }
        }
        return Optional.ofNullable(earliest);
    }

    /** Identity pair excluded after a candidate could not produce a closing impulse. */
    record BodyPair(PhysicalBody a, PhysicalBody b) { }

    /**
     * Queries one pair over a finite nonnegative duration. A present initial overlap or touch is
     * reported at time zero, including separating contacts. Trajectories hold prepared forces
     * constant; callers must recapture after any change to motion or loads.
     */
    public Optional<Contact> query(PhysicalBody a, MotionTrajectory trajectoryA, PhysicalBody b, MotionTrajectory trajectoryB, double duration) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        Objects.requireNonNull(trajectoryA, "trajectoryA");
        Objects.requireNonNull(trajectoryB, "trajectoryB");
        requireDuration(duration);
        if (a == b) {
            throw new IllegalArgumentException("A body cannot collide with itself");
        }
        if (!active(a) || !active(b)) {
            return Optional.empty();
        }
        return Optional.ofNullable(search(a, trajectoryA, b, trajectoryB, duration));
    }

    /** Checks the undeformed collider's eligibility without changing its material or contact cuts. */
    private static boolean active(PhysicalBody body) {
        return body.getCollider() != null && !body.getCollider().isFailed();
    }

    /** Validates the query horizon before capturing or evaluating trajectories. */
    private static void requireDuration(double duration) {
        if (!Double.isFinite(duration) || duration < 0) {
            throw new IllegalArgumentException("Collision duration must be finite and nonnegative");
        }
    }

    /**
     * Conservatively advances by separation divided by an upper bound on point speed. The
     * separating-axis gap is a lower bound on true distance, so this cannot step over an impact.
     * A small spatial tolerance catches grazing contacts; exhaustion is reported rather than
     * silently treating an unresolved query as collision-free.
     */
    private static Contact search(PhysicalBody a, MotionTrajectory ta, PhysicalBody b, MotionTrajectory tb, double duration) {
        MotionTrajectory.State startA = ta.at(0);
        MotionTrajectory.State startB = tb.at(0);
        MotionTrajectory.State endA = ta.at(duration);
        MotionTrajectory.State endB = tb.at(duration);
        double radiusA = sweepRadius(a);
        double radiusB = sweepRadius(b);
        double dx = startB.x() - startA.x();
        double dy = startB.y() - startA.y();
        double vx = startB.velocityX() - startA.velocityX();
        double vy = startB.velocityY() - startA.velocityY();
        double ax = startB.accelerationX() - startA.accelerationX();
        double ay = startB.accelerationY() - startA.accelerationY();
        double tolerance = Math.max(RELATIVE_DISTANCE_TOLERANCE * Math.max(1, radiusA + radiusB), 8 * Math.max(Math.max(Math.ulp(startA.x()), Math.ulp(startA.y())), Math.max(Math.ulp(startB.x()), Math.ulp(startB.y()))));
        double travel = (Math.hypot(vx, vy) + 0.5 * Math.hypot(ax, ay) * duration) * duration;
        if (Math.hypot(dx, dy) > radiusA + radiusB + travel + tolerance) {
            return null;
        }
        double speed = Math.max(Math.hypot(vx, vy), Math.hypot(endB.velocityX() - endA.velocityX(), endB.velocityY() - endA.velocityY()));
        speed += Math.max(Math.abs(startA.angularVelocity()), Math.abs(endA.angularVelocity())) * radiusA;
        speed += Math.max(Math.abs(startB.angularVelocity()), Math.abs(endB.angularVelocity())) * radiusB;
        if (!Double.isFinite(speed) || !Double.isFinite(tolerance)) {
            throw new IllegalStateException("Collision query exceeds finite numeric range");
        }
        double time = 0;
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            Contact contact = sample(a, ta.at(time), b, tb.at(time), time, tolerance);
            if (contact.separation() <= tolerance) {
                return contact;
            }
            if (speed == 0 || time == duration) {
                return null;
            }
            double step = contact.separation() / speed;
            double next = Math.min(duration, time + step);
            if (next <= time) {
                throw new SearchLimitException("Collision query cannot make numerical progress at t=" + time);
            }
            time = next;
        }
        throw new SearchLimitException("Collision query did not converge within its search budget at t=" + time);
    }

    /** Bounds all collider points about the physical center of mass, including an offset shape origin. */
    private static double sweepRadius(PhysicalBody body) {
        Point center = body.getCenterOfMass();
        return body.getCollider().getGeometry().boundingRadius() + Math.hypot(center.x(), center.y());
    }

    /** Evaluates the existing convex support features in an A-relative frame to retain precision. */
    private static Contact sample(PhysicalBody a, MotionTrajectory.State sa, PhysicalBody b, MotionTrajectory.State sb, double time, double tolerance) {
        Geometry ga = a.getCollider().getGeometry();
        Geometry gb = b.getCollider().getGeometry();
        Point ca = a.getCenterOfMass();
        Point cb = b.getCenterOfMass();
        double cosA = Math.cos(sa.heading());
        double sinA = Math.sin(sa.heading());
        double cosB = Math.cos(sb.heading());
        double sinB = Math.sin(sb.heading());
        double x = sb.x() - sa.x();
        double y = sb.y() - sa.y();
        ConvexContact.Hit hit = ConvexContact.find(ga, sa.heading(), -cosA * ca.x() + sinA * ca.y(), -sinA * ca.x() - cosA * ca.y(), gb, sb.heading(), x - cosB * cb.x() + sinB * cb.y(), y - sinB * cb.x() - cosB * cb.y());
        double normalPosition = (hit.planeA() + hit.planeB()) * 0.5;
        double rx = hit.tangentX() + hit.nx() * normalPosition;
        double ry = hit.tangentY() + hit.ny() * normalPosition;
        double relativeX = sb.velocityX() - sa.velocityX() + sa.angularVelocity() * ry - sb.angularVelocity() * (ry - y);
        double relativeY = sb.velocityY() - sa.velocityY() + sb.angularVelocity() * (rx - x) - sa.angularVelocity() * rx;
        double normalSpeed = relativeX * hit.nx() + relativeY * hit.ny();
        Kind kind = hit.depth() > tolerance ? Kind.OVERLAPPING : normalSpeed < -NORMAL_SPEED_TOLERANCE ? Kind.APPROACHING : normalSpeed > NORMAL_SPEED_TOLERANCE ? Kind.SEPARATING : Kind.TOUCHING;
        return new Contact(a, b, time, hit.nx(), hit.ny(), sa.x() + rx, sa.y() + ry, -hit.depth(), normalSpeed, kind);
    }
}
