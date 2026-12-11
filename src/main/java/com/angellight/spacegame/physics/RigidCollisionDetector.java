package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.ArrayList;
import java.util.List;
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
    private final RigidCollisionWork work;

    /** Creates a detector whose searches are not included in another solver's workload window. */
    public RigidCollisionDetector() {
        this(new RigidCollisionWork());
    }

    /** Shares active-advancer counters across current-state checks and swept trajectory searches. */
    RigidCollisionDetector(RigidCollisionWork work) {
        this.work = Objects.requireNonNull(work, "work");
    }

    /** Describes the contact at the beginning of the query or at the first predicted impact. */
    public enum Kind {
        /** Shapes penetrate beyond the spatial tolerance at the reported time. */
        OVERLAPPING,
        /** Shapes are within contact tolerance and their contact points are closing. */
        APPROACHING,
        /** Shapes are within contact tolerance and normal speed is effectively zero. */
        TOUCHING,
        /** Shapes are within contact tolerance and their contact points are moving apart. */
        SEPARATING
    }

    /**
     * The contact point and A-to-B unit normal use universe axes; time is in seconds.
     *
     * @param a first physical body in the contact pair
     * @param b second physical body in the contact pair, distinct from the first
     * @param time elapsed seconds from the start of the swept query to contact
     * @param normalX x component of the A-to-B unit normal in universe axes
     * @param normalY y component of the A-to-B unit normal in universe axes
     * @param pointX contact point x coordinate in universe axes, in meters
     * @param pointY contact point y coordinate in universe axes, in meters
     * @param separation signed gap in meters, negative for overlap
     * @param normalSpeed relative contact-point speed along the normal in m/s, negative when closing
     * @param kind classification based on penetration and relative normal speed
     */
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
     * retain registry order. Bodies without colliders are skipped. Each body's trajectory is
     * captured once from its current prepared forces; neither bodies nor the registry are changed.
     *
     * @param registry registry whose distinct bodies are candidates for collision
     * @param duration simulated time horizon in seconds, finite and nonnegative
     * @return earliest reported contact, or an empty optional if no candidate pair touches
     */
    public Optional<Contact> earliest(PhysicsRegistry registry, double duration) {
        return findEarliest(registry, duration, false, Set.of());
    }

    /**
     * Finds the earliest closing impact suitable for one-shot normal response. Initial
     * overlaps, touching or separating contacts are excluded so they cannot hide a later
     * actionable pair in the registry.
     *
     * @param registry registry whose distinct bodies are candidates for collision
     * @param duration simulated time horizon in seconds, finite and nonnegative
     * @return earliest closing contact eligible for an impulse, or an empty optional if none occurs
     */
    public Optional<Contact> earliestImpact(PhysicsRegistry registry, double duration) {
        return earliestImpact(registry, duration, Set.of());
    }

    /** Finds every approaching impact within the detector's time-coincidence tolerance of the first. */
    List<Contact> earliestImpactBatch(PhysicsRegistry registry, double duration, Set<BodyPair> ignoredPairs) {
        return earliestImpactBatch(registry, duration, ignoredPairs, Set.of());
    }

    /** Persistent pairs suppress a repeated zero-time impact while remaining searchable after separation. */
    List<Contact> earliestImpactBatch(PhysicsRegistry registry, double duration, Set<BodyPair> ignoredPairs, Set<BodyPair> persistentPairs) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(ignoredPairs, "ignoredPairs");
        Objects.requireNonNull(persistentPairs, "persistentPairs");
        requireDuration(duration);
        int count = registry.bodies.size();
        MotionTrajectory[] trajectories = new MotionTrajectory[count];
        for (int i = 0; i < count; i++) {
            PhysicalBody body = registry.bodies.get(i);
            if (active(body)) {
                trajectories[i] = MotionTrajectory.capture(body);
            }
        }
        List<Contact> earliest = new ArrayList<>();
        double earliestTime = Double.POSITIVE_INFINITY;
        double timeTolerance = eventTimeTolerance(duration);
        for (int i = 0; i < count; i++) {
            if (trajectories[i] == null) {
                continue;
            }
            for (int j = i + 1; j < count; j++) {
                if (trajectories[j] == null) {
                    continue;
                }
                PhysicalBody a = registry.bodies.get(i);
                PhysicalBody b = registry.bodies.get(j);
                if (ignoredPairs.contains(new BodyPair(a, b))) {
                    continue;
                }
                double limit = earliest.isEmpty() ? duration : Math.min(duration, earliestTime + timeTolerance);
                work.trajectoryCheck();
                Contact contact = searchImpact(a, trajectories[i], b, trajectories[j], limit, work);
                if (contact == null || contact.kind() != Kind.APPROACHING) {
                    continue;
                }
                BodyPair pair = new BodyPair(a, b);
                if (contact.time() == 0 && persistentPairs.contains(pair)) {
                    continue;
                }
                if (contact.time() < earliestTime - timeTolerance) {
                    earliest.clear();
                    earliest.add(contact);
                    earliestTime = contact.time();
                } else if (Math.abs(contact.time() - earliestTime) <= timeTolerance) {
                    earliest.add(contact);
                    earliestTime = Math.min(earliestTime, contact.time());
                }
            }
        }
        return List.copyOf(earliest);
    }

    /** Skips pairs temporarily rejected by a caller while preserving registry pair order. */
    Optional<Contact> earliestImpact(PhysicsRegistry registry, double duration, Set<BodyPair> ignoredPairs) {
        List<Contact> contacts = earliestImpactBatch(registry, duration, ignoredPairs);
        return contacts.isEmpty() ? Optional.empty() : Optional.of(contacts.get(0));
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
                work.trajectoryCheck();
                Contact contact = impactsOnly
                        ? searchImpact(registry.bodies.get(i), trajectories[i], registry.bodies.get(j), trajectories[j], limit, work)
                        : search(registry.bodies.get(i), trajectories[i], registry.bodies.get(j), trajectories[j], limit, work);
                if (contact != null && (!impactsOnly || contact.kind() == Kind.APPROACHING) && (earliest == null || contact.time() < earliest.time())) {
                    earliest = contact;
                }
            }
        }
        return Optional.ofNullable(earliest);
    }

    /** Identity pair excluded after a candidate could not produce a closing impulse. */
    record BodyPair(PhysicalBody a, PhysicalBody b) { }

    /** Returns every pair touching or overlapping at the current instant in registry order. */
    List<Contact> contactsAtCurrentState(PhysicsRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        int count = registry.bodies.size();
        MotionTrajectory[] trajectories = new MotionTrajectory[count];
        for (int i = 0; i < count; i++) {
            PhysicalBody body = registry.bodies.get(i);
            if (active(body)) {
                trajectories[i] = MotionTrajectory.capture(body);
            }
        }
        List<Contact> contacts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (trajectories[i] == null) {
                continue;
            }
            for (int j = i + 1; j < count; j++) {
                if (trajectories[j] == null) {
                    continue;
                }
                PhysicalBody a = registry.bodies.get(i);
                PhysicalBody b = registry.bodies.get(j);
                work.trajectoryCheck();
                MotionTrajectory.State stateA = trajectories[i].at(0);
                MotionTrajectory.State stateB = trajectories[j].at(0);
                double tolerance = distanceTolerance(a, stateA, b, stateB);
                Contact contact = sample(a, stateA, b, stateB, 0, tolerance);
                if (contact.separation() <= tolerance) {
                    contacts.add(contact);
                }
            }
        }
        return List.copyOf(contacts);
    }

    /** Returns the detector's current world-space contact tolerance for one body pair. */
    double spatialTolerance(PhysicalBody a, PhysicalBody b) {
        return distanceTolerance(a, MotionTrajectory.capture(a).at(0), b, MotionTrajectory.capture(b).at(0));
    }

    /** Samples signed separation for diagnostics even when the pair is currently outside contact tolerance. */
    Contact contactAtCurrentState(PhysicalBody a, PhysicalBody b) {
        if (!active(a) || !active(b)) {
            return null;
        }
        MotionTrajectory.State stateA = MotionTrajectory.capture(a).at(0);
        MotionTrajectory.State stateB = MotionTrajectory.capture(b).at(0);
        double tolerance = distanceTolerance(a, stateA, b, stateB);
        return sample(a, stateA, b, stateB, 0, tolerance);
    }

    /**
     * Queries one pair over a finite nonnegative duration. A present initial overlap or touch is
     * reported at time zero, including separating contacts. Trajectories hold prepared forces
     * constant; callers must recapture after any change to motion or loads.
     *
     * @param a first physical body in the contact pair
     * @param trajectoryA captured inertial trajectory of the first body
     * @param b second physical body in the contact pair, distinct from the first
     * @param trajectoryB captured inertial trajectory of the second body
     * @param duration simulated time horizon in seconds, finite and nonnegative
     * @return earliest reported contact including any initial touch or overlap, or an empty optional
     * @throws IllegalArgumentException if both arguments identify the same body or the duration is negative or
     *     nonfinite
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
        work.trajectoryCheck();
        return Optional.ofNullable(search(a, trajectoryA, b, trajectoryB, duration, work));
    }

    /** Checks whether both physical bodies have collision geometry. */
    private static boolean active(PhysicalBody body) {
        return body.getCollider() != null;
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
    private static Contact search(PhysicalBody a, MotionTrajectory ta, PhysicalBody b, MotionTrajectory tb, double duration, RigidCollisionWork work) {
        return searchFrom(a, ta, b, tb, 0, duration, work);
    }

    /** Skips an initial non-closing contact only after its trajectory has clearly separated. */
    private static Contact searchImpact(PhysicalBody a, MotionTrajectory ta, PhysicalBody b, MotionTrajectory tb, double duration, RigidCollisionWork work) {
        double startTime = 0;
        for (int attempt = 0; attempt < 8 && startTime < duration; attempt++) {
            Contact contact = searchFrom(a, ta, b, tb, startTime, duration, work);
            if (contact == null || contact.kind() == Kind.APPROACHING) {
                return contact;
            }
            double departureTime = departureTime(contact, ta, tb, duration);
            if (!(departureTime > startTime) || departureTime >= duration) {
                return null;
            }
            startTime = departureTime;
        }
        return null;
    }

    /** Estimates when a separating contact has opened beyond tolerance under its constant loads. */
    private static double departureTime(Contact contact, MotionTrajectory ta, MotionTrajectory tb, double duration) {
        if (contact.kind() == Kind.OVERLAPPING) {
            return Double.NaN;
        }
        MotionTrajectory.State stateA = ta.at(contact.time());
        MotionTrajectory.State stateB = tb.at(contact.time());
        Vec2Like armA = arm(contact, stateA);
        Vec2Like armB = arm(contact, stateB);
        double nx = contact.normalX();
        double ny = contact.normalY();
        double accelerationAX = pointAccelerationX(stateA, armA.x(), armA.y());
        double accelerationAY = pointAccelerationY(stateA, armA.x(), armA.y());
        double accelerationBX = pointAccelerationX(stateB, armB.x(), armB.y());
        double accelerationBY = pointAccelerationY(stateB, armB.x(), armB.y());
        double normalAcceleration = (accelerationBX - accelerationAX) * nx + (accelerationBY - accelerationAY) * ny;
        double normalSpeed = contact.normalSpeed();
        if (!Double.isFinite(normalAcceleration) || normalSpeed <= NORMAL_SPEED_TOLERANCE) {
            return Double.NaN;
        }
        if (normalAcceleration >= 0) {
            return Double.NaN;
        }
        double tolerance = distanceTolerance(contact.a(), stateA, contact.b(), stateB);
        double targetSeparation = Math.max(4 * tolerance, contact.separation() + 2 * tolerance);
        double openingDistance = targetSeparation - contact.separation();
        double discriminant = normalSpeed * normalSpeed + 2 * normalAcceleration * openingDistance;
        if (discriminant <= 0) {
            return Double.NaN;
        }
        double openingTime = 2 * openingDistance / (normalSpeed + Math.sqrt(discriminant));
        double departureTime = contact.time() + openingTime;
        return Double.isFinite(departureTime) && departureTime < duration ? departureTime : Double.NaN;
    }

    /** Conservatively advances a pair query beginning at an elapsed time within the trajectory. */
    private static Contact searchFrom(PhysicalBody a, MotionTrajectory ta, PhysicalBody b, MotionTrajectory tb, double startTime, double duration, RigidCollisionWork work) {
        MotionTrajectory.State startA = ta.at(startTime);
        MotionTrajectory.State startB = tb.at(startTime);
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
        double tolerance = distanceTolerance(a, startA, b, startB);
        double horizon = duration - startTime;
        double travel = (Math.hypot(vx, vy) + 0.5 * Math.hypot(ax, ay) * horizon) * horizon;
        if (Math.hypot(dx, dy) > radiusA + radiusB + travel + tolerance) {
            return null;
        }
        double speed = Math.max(Math.hypot(vx, vy), Math.hypot(endB.velocityX() - endA.velocityX(), endB.velocityY() - endA.velocityY()));
        speed += Math.max(Math.abs(startA.angularVelocity()), Math.abs(endA.angularVelocity())) * radiusA;
        speed += Math.max(Math.abs(startB.angularVelocity()), Math.abs(endB.angularVelocity())) * radiusB;
        if (!Double.isFinite(speed) || !Double.isFinite(tolerance)) {
            throw new IllegalStateException("Collision query exceeds finite numeric range");
        }
        double time = startTime;
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            work.sweepIteration();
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
                work.searchLimitHit();
                throw new SearchLimitException("Collision query cannot make numerical progress at t=" + time);
            }
            time = next;
        }
        work.searchLimitHit();
        throw new SearchLimitException("Collision query did not converge within its search budget at t=" + time);
    }

    /** Computes the shared scale-aware geometric tolerance used by queries and contact support. */
    private static double distanceTolerance(PhysicalBody a, MotionTrajectory.State stateA, PhysicalBody b, MotionTrajectory.State stateB) {
        double radiusA = sweepRadius(a);
        double radiusB = sweepRadius(b);
        double coordinateUlp = Math.max(Math.max(Math.ulp(stateA.x()), Math.ulp(stateA.y())), Math.max(Math.ulp(stateB.x()), Math.ulp(stateB.y())));
        return Math.max(RELATIVE_DISTANCE_TOLERANCE * Math.max(1, radiusA + radiusB), 8 * coordinateUlp);
    }

    /** Keeps only events coincident within floating-point interval precision. */
    private static double eventTimeTolerance(double duration) {
        return Math.max(1e-12 * duration, 16 * Math.ulp(duration));
    }

    /** Contact-point displacement from a trajectory's center of mass at the sampled state. */
    private static Vec2Like arm(Contact contact, MotionTrajectory.State state) {
        return new Vec2Like(contact.pointX() - state.x(), contact.pointY() - state.y());
    }

    /** Includes translational, angular-acceleration and centripetal terms at a body point. */
    private static double pointAccelerationX(MotionTrajectory.State state, double armX, double armY) {
        return state.accelerationX() - state.angularAcceleration() * armY - state.angularVelocity() * state.angularVelocity() * armX;
    }

    /** Includes translational, angular-acceleration and centripetal terms at a body point. */
    private static double pointAccelerationY(MotionTrajectory.State state, double armX, double armY) {
        return state.accelerationY() + state.angularAcceleration() * armX - state.angularVelocity() * state.angularVelocity() * armY;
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

    private record Vec2Like(double x, double y) { }
}
