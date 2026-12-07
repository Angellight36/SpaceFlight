package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.math.Vec2;

/** Enforces persistent rigid support with near-zero-slip static friction and no geometric deformation. */
final class RigidContactSolver {
    private static final int MAX_POSITION_ITERATIONS = 48;
    private static final int MAX_CONSTRAINT_ITERATIONS = 1024;
    private static final double POSITION_RELAXATION = 0.8;
    private static final double CONSTRAINT_RELAXATION = 1.9;
    private static final double FRICTION_RELAXATION = 0.8;
    private static final double NORMAL_SPEED_TOLERANCE = 1e-9;
    private static final double STATIC_SPEED_TOLERANCE = 0.05;
    private static final double ACCELERATION_TOLERANCE = 1e-10;
    private final RigidCollisionDetector detector = new RigidCollisionDetector();

    /**
     * Corrects existing overlaps and prepares temporary support forces for contacts that
     * were already active or are touching without closing. A new closing contact is left for the
     * swept impact response so restitution is applied once. Call {@link PreparedLoads#close()} after
     * advancing one uninterrupted trajectory segment.
     *
     * @param registry registered bodies whose prepared loads and rigid contacts are authoritative
     * @param persistentPairs contact identities retained across event segments
     * @param segmentDuration time available for static-friction impulse budgeting
     */
    PreparedLoads prepare(PhysicsRegistry registry, Set<RigidCollisionDetector.BodyPair> persistentPairs, double segmentDuration) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(persistentPairs, "persistentPairs");
        if (!Double.isFinite(segmentDuration) || segmentDuration <= 0) {
            throw new IllegalArgumentException("Contact segment duration must be positive and finite");
        }

        List<RigidCollisionDetector.Contact> contacts = detector.contactsAtCurrentState(registry);
        Set<RigidCollisionDetector.BodyPair> presentPairs = pairs(contacts);
        persistentPairs.retainAll(presentPairs);
        for (RigidCollisionDetector.Contact contact : contacts) {
            RigidCollisionDetector.BodyPair pair = pair(contact);
            double tolerance = detector.spatialTolerance(contact.a(), contact.b());
            if (contact.separation() < -tolerance || contact.normalSpeed() >= -NORMAL_SPEED_TOLERANCE) {
                persistentPairs.add(pair);
            }
        }

        correctOverlaps(registry, persistentPairs);

        contacts = detector.contactsAtCurrentState(registry);
        presentPairs = pairs(contacts);
        persistentPairs.retainAll(presentPairs);
        for (RigidCollisionDetector.Contact contact : contacts) {
            if (contact.kind() != RigidCollisionDetector.Kind.APPROACHING) {
                persistentPairs.add(pair(contact));
            }
        }
        contacts = contactsAtRestingNormalSpeed(persistentContacts(contacts, persistentPairs));
        List<ConstraintRow> supportRows = accelerationRows(contacts);
        solveForces(supportRows);
        applyVelocityConstraints(registry, contacts, supportRows, segmentDuration);

        contacts = detector.contactsAtCurrentState(registry);
        persistentPairs.retainAll(pairs(contacts));
        contacts = contactsAtRestingNormalSpeed(persistentContacts(contacts, persistentPairs));
        List<ConstraintRow> rows = accelerationRows(contacts);
        solveForces(rows);
        return applyReactionForces(registry, rows);
    }

    /** Returns pair identities in the detector's stable registry ordering. */
    private static Set<RigidCollisionDetector.BodyPair> pairs(List<RigidCollisionDetector.Contact> contacts) {
        Set<RigidCollisionDetector.BodyPair> pairs = new HashSet<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            pairs.add(pair(contact));
        }
        return pairs;
    }

    /** Creates the identity pair used by the detector for one contact. */
    private static RigidCollisionDetector.BodyPair pair(RigidCollisionDetector.Contact contact) {
        return new RigidCollisionDetector.BodyPair(contact.a(), contact.b());
    }

    /** Selects only contacts already established as persistent, leaving new closing impacts alone. */
    private static List<RigidCollisionDetector.Contact> persistentContacts(List<RigidCollisionDetector.Contact> contacts, Set<RigidCollisionDetector.BodyPair> persistentPairs) {
        List<RigidCollisionDetector.Contact> selected = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            if (persistentPairs.contains(pair(contact))) {
                selected.add(contact);
            }
        }
        return selected;
    }

    /** Applies non-restitution normal correction and bounded static impulses to established contacts. */
    private static void applyVelocityConstraints(PhysicsRegistry registry, List<RigidCollisionDetector.Contact> contacts, List<ConstraintRow> supportRows, double segmentDuration) {
        List<ConstraintRow> rows = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            ConstraintRow support = normalRowFor(supportRows, contact);
            ConstraintRow normal = new ConstraintRow(contact, contact.normalX(), contact.normalY(), contact.normalSpeed());
            if (support != null && support.tangentPartner() != null) {
                Vec2 armA = arm(contact, contact.a());
                Vec2 armB = arm(contact, contact.b());
                double tangentSpeed = relativePointVelocity(contact, armA, armB, -contact.normalY(), contact.normalX());
                if (Math.abs(tangentSpeed) <= STATIC_SPEED_TOLERANCE) {
                    double friction = support.frictionCoefficient();
                    ConstraintRow tangent = new ConstraintRow(contact, -contact.normalY(), contact.normalX(), tangentSpeed);
                    normal.setTangentPartner(tangent, friction);
                    normal.setSupportImpulse(Math.max(0, support.lambda()) * segmentDuration);
                    tangent.setNormalPartner(normal, friction);
                    rows.add(normal);
                    rows.add(tangent);
                    continue;
                }
            }
            rows.add(normal);
        }
        if (rows.isEmpty()) {
            return;
        }
        solveVelocities(rows);
        applyConstraintImpulses(registry, rows);
    }

    /** Solves unilateral normal and Coulomb-bounded near-zero-slip velocity constraints. */
    private static void solveVelocities(List<ConstraintRow> rows) {
        double[][] matrix = inverseMassMatrix(rows);
        double relaxation = frictionRelaxation(rows);
        for (int iteration = 0; iteration < MAX_CONSTRAINT_ITERATIONS; iteration++) {
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                ConstraintRow row = rows.get(rowIndex);
                double diagonal = matrix[rowIndex][rowIndex];
                double speed = row.baseValue();
                for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                    ConstraintRow other = rows.get(otherIndex);
                    speed += matrix[rowIndex][otherIndex] * other.lambda();
                }
                double next = row.lambda() - relaxation * speed / diagonal;
                if (row.normalPartner() == null) {
                    row.setLambda(Math.max(0, next));
                    if (row.tangentPartner() != null) {
                        clampTangent(row.tangentPartner(), tangentImpulseBound(row.tangentPartner()));
                    }
                } else {
                    double bound = tangentImpulseBound(row);
                    row.setLambda(Math.max(-bound, Math.min(bound, next)));
                }
            }
            if (maximumVelocityViolation(rows, matrix) <= NORMAL_SPEED_TOLERANCE) {
                return;
            }
        }
        double residual = maximumVelocityViolation(rows, matrix);
        if (residual > NORMAL_SPEED_TOLERANCE * 8) {
            throw new ContactResolutionException("Persistent contact velocity constraints did not converge; residual=" + residual);
        }
    }

    /** Measures contact complementarity while allowing an impulse at the friction bound to initiate slip. */
    private static double maximumVelocityViolation(List<ConstraintRow> rows, double[][] matrix) {
        double maximum = 0;
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            ConstraintRow row = rows.get(rowIndex);
            double speed = row.baseValue();
            for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                speed += matrix[rowIndex][otherIndex] * rows.get(otherIndex).lambda();
            }
            double violation;
            if (row.normalPartner() == null) {
                violation = row.lambda() > 0 ? Math.abs(speed) : Math.max(0, -speed);
            } else {
                double bound = tangentImpulseBound(row);
                double limitTolerance = 1e-12 * Math.max(1, bound);
                if (bound <= limitTolerance) {
                    violation = 0;
                } else if (row.lambda() >= bound - limitTolerance) {
                    violation = Math.max(0, speed);
                } else if (row.lambda() <= -bound + limitTolerance) {
                    violation = Math.max(0, -speed);
                } else {
                    violation = Math.abs(speed);
                }
            }
            maximum = Math.max(maximum, violation);
        }
        return maximum;
    }

    /** Applies all solved contact impulses while preserving unaffected child world velocities. */
    private static void applyConstraintImpulses(PhysicsRegistry registry, List<ConstraintRow> rows) {
        IdentityHashMap<PhysicalBody, LoadAccumulator> impulses = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            impulses.put(body, new LoadAccumulator());
        }
        for (ConstraintRow row : rows) {
            double magnitude = row.lambda();
            if (magnitude == 0) {
                continue;
            }
            accumulateContactLoad(impulses, row.contact(), row.axisX(), row.axisY(), magnitude);
        }
        List<BodyMotion> motions = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) {
            LoadAccumulator impulse = impulses.get(body);
            Vec2 velocity = body.getVelocity();
            motions.add(new BodyMotion(body, new Vec2(velocity.x + impulse.x / body.getMass(), velocity.y + impulse.y / body.getMass()), body.getAngularVelocity() + impulse.torque / body.getMomentOfInertia()));
        }
        commitMotionsParentFirst(motions);
    }

    /** Projects deep overlap out in small non-energy-producing translations, iterating all pairs. */
    private void correctOverlaps(PhysicsRegistry registry, Set<RigidCollisionDetector.BodyPair> persistentPairs) {
        for (int iteration = 0; iteration < MAX_POSITION_ITERATIONS; iteration++) {
            List<RigidCollisionDetector.Contact> contacts = detector.contactsAtCurrentState(registry);
            IdentityHashMap<PhysicalBody, Vec2> positions = new IdentityHashMap<>();
            for (PhysicalBody body : registry.bodies) {
                positions.put(body, body.getPosition());
            }
            boolean moved = false;
            for (RigidCollisionDetector.Contact contact : contacts) {
                double tolerance = detector.spatialTolerance(contact.a(), contact.b());
                double penetration = -contact.separation() - 0.1 * tolerance;
                if (penetration <= 0) {
                    continue;
                }
                persistentPairs.add(pair(contact));
                double inverseMassA = 1 / contact.a().getMass();
                double inverseMassB = 1 / contact.b().getMass();
                double inverseMassSum = inverseMassA + inverseMassB;
                if (!Double.isFinite(inverseMassSum) || inverseMassSum <= 0) {
                    throw new ContactResolutionException("Overlapping contact has no finite translational mass");
                }
                double correction = POSITION_RELAXATION * penetration;
                Vec2 positionA = positions.get(contact.a());
                Vec2 positionB = positions.get(contact.b());
                positionA.x -= contact.normalX() * correction * inverseMassA / inverseMassSum;
                positionA.y -= contact.normalY() * correction * inverseMassA / inverseMassSum;
                positionB.x += contact.normalX() * correction * inverseMassB / inverseMassSum;
                positionB.y += contact.normalY() * correction * inverseMassB / inverseMassSum;
                moved = true;
            }
            if (!moved) {
                return;
            }
            commitPositionsParentFirst(registry, positions);
        }

        for (RigidCollisionDetector.Contact contact : detector.contactsAtCurrentState(registry)) {
            double tolerance = detector.spatialTolerance(contact.a(), contact.b());
            if (contact.separation() < -8 * tolerance) {
                throw new ContactResolutionException("Overlapping contact correction did not converge");
            }
        }
    }

    /** Captures and commits world positions parent-first so frame changes do not displace other bodies. */
    private static void commitPositionsParentFirst(PhysicsRegistry registry, IdentityHashMap<PhysicalBody, Vec2> positions) {
        List<PhysicalBody> bodies = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) {
            bodies.add(body);
        }
        sortParentFirst(bodies);
        for (PhysicalBody body : bodies) {
            Vec2 position = positions.get(body);
            body.setPosition(position.x, position.y);
        }
    }

    /** Returns active contact rows whose normal speed is small enough to sustain support. */
    private static List<RigidCollisionDetector.Contact> contactsAtRestingNormalSpeed(List<RigidCollisionDetector.Contact> contacts) {
        List<RigidCollisionDetector.Contact> selected = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            if (contact.normalSpeed() <= NORMAL_SPEED_TOLERANCE) {
                selected.add(contact);
            }
        }
        return selected;
    }

    /** Builds support constraints and adds static-friction rows only for nearly stationary contact points. */
    private static List<ConstraintRow> accelerationRows(List<RigidCollisionDetector.Contact> contacts) {
        List<ConstraintRow> rows = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            Vec2 armA = arm(contact, contact.a());
            Vec2 armB = arm(contact, contact.b());
            Vec2 accelerationA = pointAcceleration(contact.a(), armA);
            Vec2 accelerationB = pointAcceleration(contact.b(), armB);
            double relativeX = accelerationB.x - accelerationA.x;
            double relativeY = accelerationB.y - accelerationA.y;
            ConstraintRow normal = new ConstraintRow(contact, contact.normalX(), contact.normalY(), relativeX * contact.normalX() + relativeY * contact.normalY());
            rows.add(normal);

            double tangentSpeed = relativePointVelocity(contact, armA, armB, -contact.normalY(), contact.normalX());
            double friction = staticFriction(contact);
            if (friction > 0 && Math.abs(tangentSpeed) <= STATIC_SPEED_TOLERANCE) {
                ConstraintRow tangent = new ConstraintRow(contact, -contact.normalY(), contact.normalX(), relativeX * -contact.normalY() + relativeY * contact.normalX());
                normal.setTangentPartner(tangent, friction);
                tangent.setNormalPartner(normal, friction);
                rows.add(tangent);
            }
        }
        return rows;
    }

    /** Returns the geometric-mean static coefficient used by the existing collider material convention. */
    private static double staticFriction(RigidCollisionDetector.Contact contact) {
        double frictionA = contact.a().getCollider().getStaticFriction();
        double frictionB = contact.b().getCollider().getStaticFriction();
        double combined = Math.sqrt(frictionA) * Math.sqrt(frictionB);
        if (!Double.isFinite(combined)) {
            throw new ContactResolutionException("Static friction coefficient is outside the supported numeric range");
        }
        return combined;
    }

    /** Measures relative contact-point speed along an arbitrary world-space axis. */
    private static double relativePointVelocity(RigidCollisionDetector.Contact contact, Vec2 armA, Vec2 armB, double axisX, double axisY) {
        Vec2 velocityA = contact.a().getVelocity();
        Vec2 velocityB = contact.b().getVelocity();
        double pointVelocityAX = velocityA.x - contact.a().getAngularVelocity() * armA.y;
        double pointVelocityAY = velocityA.y + contact.a().getAngularVelocity() * armA.x;
        double pointVelocityBX = velocityB.x - contact.b().getAngularVelocity() * armB.y;
        double pointVelocityBY = velocityB.y + contact.b().getAngularVelocity() * armB.x;
        return (pointVelocityBX - pointVelocityAX) * axisX + (pointVelocityBY - pointVelocityAY) * axisY;
    }

    /** Solves normal and bounded static-friction support forces with projected Gauss-Seidel iterations. */
    private static void solveForces(List<ConstraintRow> rows) {
        double[][] matrix = inverseMassMatrix(rows);
        double relaxation = frictionRelaxation(rows);
        for (int iteration = 0; iteration < MAX_CONSTRAINT_ITERATIONS; iteration++) {
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                ConstraintRow row = rows.get(rowIndex);
                double diagonal = matrix[rowIndex][rowIndex];
                double acceleration = row.baseValue();
                for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                    acceleration += matrix[rowIndex][otherIndex] * rows.get(otherIndex).lambda();
                }
                double next = row.lambda() - relaxation * acceleration / diagonal;
                if (row.normalPartner() == null) {
                    row.setLambda(Math.max(0, next));
                    if (row.tangentPartner() != null) {
                        clampTangent(row.tangentPartner(), row.lambda(), row.frictionCoefficient());
                    }
                } else {
                    double bound = row.frictionCoefficient() * row.normalPartner().lambda();
                    row.setLambda(Math.max(-bound, Math.min(bound, next)));
                }
            }
            if (maximumAccelerationViolation(rows, matrix) <= ACCELERATION_TOLERANCE) {
                break;
            }
            if (iteration == MAX_CONSTRAINT_ITERATIONS - 1) {
                throw new ContactResolutionException("Persistent contact force constraints did not converge; residual=" + maximumAccelerationViolation(rows, matrix));
            }
        }
    }

    /** Measures complementarity error, allowing a saturated static-friction row to begin sliding. */
    private static double maximumAccelerationViolation(List<ConstraintRow> rows, double[][] matrix) {
        double maximum = 0;
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            ConstraintRow row = rows.get(rowIndex);
            double acceleration = row.baseValue();
            for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                acceleration += matrix[rowIndex][otherIndex] * rows.get(otherIndex).lambda();
            }
            double violation;
            if (row.normalPartner() == null) {
                violation = row.lambda() > 0 ? Math.abs(acceleration) : Math.max(0, -acceleration);
            } else {
                double bound = row.frictionCoefficient() * row.normalPartner().lambda();
                double limitTolerance = 1e-12 * Math.max(1, bound);
                if (bound <= limitTolerance) {
                    violation = 0;
                } else if (row.lambda() >= bound - limitTolerance) {
                    violation = Math.max(0, acceleration);
                } else if (row.lambda() <= -bound + limitTolerance) {
                    violation = Math.max(0, -acceleration);
                } else {
                    violation = Math.abs(acceleration);
                }
            }
            maximum = Math.max(maximum, violation);
        }
        return maximum;
    }

    /** Uses a conservative relaxation factor for coupled normal/tangent rows. */
    private static double frictionRelaxation(List<ConstraintRow> rows) {
        for (ConstraintRow row : rows) {
            if (row.normalPartner() != null || row.tangentPartner() != null) {
                return FRICTION_RELAXATION;
            }
        }
        return CONSTRAINT_RELAXATION;
    }

    /** Captures the symmetric axis-aligned effective-mass matrix, including rotational coupling. */
    private static double[][] inverseMassMatrix(List<ConstraintRow> rows) {
        double[][] matrix = new double[rows.size()][rows.size()];
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            for (int otherIndex = 0; otherIndex <= rowIndex; otherIndex++) {
                double value = inverseMass(rows.get(rowIndex), rows.get(otherIndex));
                matrix[rowIndex][otherIndex] = value;
                matrix[otherIndex][rowIndex] = value;
            }
        }
        return matrix;
    }

    /** Applies solved equal-and-opposite contact forces temporarily for one trajectory segment. */
    private static PreparedLoads applyReactionForces(PhysicsRegistry registry, List<ConstraintRow> rows) {
        IdentityHashMap<PhysicalBody, LoadAccumulator> loads = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            loads.put(body, new LoadAccumulator());
        }
        for (ConstraintRow row : rows) {
            if (row.lambda() != 0) {
                accumulateContactLoad(loads, row.contact(), row.axisX(), row.axisY(), row.lambda());
            }
        }
        List<PreparedLoad> prepared = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) {
            LoadAccumulator load = loads.get(body);
            if (load.x == 0 && load.y == 0 && load.torque == 0) {
                continue;
            }
            Vec2 forceBefore = body.getAccumulatedForce();
            double torqueBefore = body.getAccumulatedTorque();
            body.addForce(load.x, load.y);
            body.addTorque(load.torque);
            prepared.add(new PreparedLoad(body, forceBefore, torqueBefore));
        }
        return new PreparedLoads(prepared);
    }

    /** Adds an axis-aligned contact load to both bodies with its center-of-mass torques. */
    private static void accumulateContactLoad(IdentityHashMap<PhysicalBody, LoadAccumulator> loads, RigidCollisionDetector.Contact contact, double axisX, double axisY, double magnitude) {
        double forceX = axisX * magnitude;
        double forceY = axisY * magnitude;
        Vec2 armA = arm(contact, contact.a());
        Vec2 armB = arm(contact, contact.b());
        LoadAccumulator loadA = loads.get(contact.a());
        LoadAccumulator loadB = loads.get(contact.b());
        loadA.x -= forceX;
        loadA.y -= forceY;
        loadA.torque -= armA.x * forceY - armA.y * forceX;
        loadB.x += forceX;
        loadB.y += forceY;
        loadB.torque += armB.x * forceY - armB.y * forceX;
    }

    /** Computes force-driven point acceleration, including angular and centripetal terms. */
    private static Vec2 pointAcceleration(PhysicalBody body, Vec2 arm) {
        Vec2 force = body.getAccumulatedForceRef();
        double alpha = body.getAccumulatedTorque() / body.getMomentOfInertia();
        double omega = body.getAngularVelocity();
        return new Vec2(force.x / body.getMass() - alpha * arm.y - omega * omega * arm.x, force.y / body.getMass() + alpha * arm.x - omega * omega * arm.y);
    }

    /** Returns the center-of-mass arm from a world contact sample. */
    private static Vec2 arm(RigidCollisionDetector.Contact contact, PhysicalBody body) {
        Vec2 position = body.getPosition();
        return new Vec2(contact.pointX() - position.x, contact.pointY() - position.y);
    }

    /** Returns the effective inverse mass shared by two contact rows on arbitrary contact axes. */
    private static double inverseMass(ConstraintRow first, ConstraintRow second) {
        double sum = 0;
        sum += inverseMassContribution(first, second, first.contact().a());
        sum += inverseMassContribution(first, second, first.contact().b());
        return sum;
    }

    /** Adds one body's translational and rotational contribution to the contact matrix. */
    private static double inverseMassContribution(ConstraintRow first, ConstraintRow second, PhysicalBody body) {
        double firstSign = contactSign(first.contact(), body);
        double secondSign = contactSign(second.contact(), body);
        if (firstSign == 0 || secondSign == 0) {
            return 0;
        }
        double dot = first.axisX() * second.axisX() + first.axisY() * second.axisY();
        Vec2 firstArm = arm(first.contact(), body);
        Vec2 secondArm = arm(second.contact(), body);
        double firstMoment = firstArm.x * first.axisY() - firstArm.y * first.axisX();
        double secondMoment = secondArm.x * second.axisY() - secondArm.y * second.axisX();
        return firstSign * secondSign * (dot / body.getMass() + firstMoment * secondMoment / body.getMomentOfInertia());
    }

    /** Keeps a tangent load within its static Coulomb bound after the normal estimate changes. */
    private static void clampTangent(ConstraintRow tangent, double normalLoad, double friction) {
        double bound = friction * normalLoad;
        tangent.setLambda(Math.max(-bound, Math.min(bound, tangent.lambda())));
    }

    /** Clamps a static-friction impulse to the contact's current impulse budget. */
    private static void clampTangent(ConstraintRow tangent, double bound) {
        tangent.setLambda(Math.max(-bound, Math.min(bound, tangent.lambda())));
    }

    /** Returns the support and normal-correction impulse available to a static tangential row. */
    private static double tangentImpulseBound(ConstraintRow tangent) {
        ConstraintRow normal = tangent.normalPartner();
        return tangent.frictionCoefficient() * (normal.lambda() + normal.supportImpulse());
    }

    /** Finds the solved normal support row associated with one contact sample. */
    private static ConstraintRow normalRowFor(List<ConstraintRow> rows, RigidCollisionDetector.Contact contact) {
        for (ConstraintRow row : rows) {
            if (row.contact() == contact && row.normalPartner() == null) {
                return row;
            }
        }
        return null;
    }

    /** Returns -1 for contact A, +1 for contact B, or zero for an unrelated body. */
    private static double contactSign(RigidCollisionDetector.Contact contact, PhysicalBody body) {
        if (contact.a() == body) {
            return -1;
        }
        if (contact.b() == body) {
            return 1;
        }
        return 0;
    }

    /** Commits universe-axis velocity changes parent-first. */
    private static void commitMotionsParentFirst(List<BodyMotion> motions) {
        List<BodyMotion> ordered = new ArrayList<>(motions);
        for (int i = 1; i < ordered.size(); i++) {
            BodyMotion value = ordered.get(i);
            int depth = value.body().getCoordinateFrame().getDepth();
            int j = i - 1;
            while (j >= 0 && ordered.get(j).body().getCoordinateFrame().getDepth() > depth) {
                ordered.set(j + 1, ordered.get(j));
                j--;
            }
            ordered.set(j + 1, value);
        }
        for (BodyMotion motion : ordered) {
            motion.body().setVelocity(motion.velocity());
            motion.body().setAngularVelocity(motion.angularVelocity());
        }
    }

    /** Sorts body position commits by reference-frame depth without changing registry order. */
    private static void sortParentFirst(List<PhysicalBody> bodies) {
        for (int i = 1; i < bodies.size(); i++) {
            PhysicalBody value = bodies.get(i);
            int depth = value.getCoordinateFrame().getDepth();
            int j = i - 1;
            while (j >= 0 && bodies.get(j).getCoordinateFrame().getDepth() > depth) {
                bodies.set(j + 1, bodies.get(j));
                j--;
            }
            bodies.set(j + 1, value);
        }
    }

    /** A contact constraint failed to converge and advancement must not continue unchecked. */
    static final class ContactResolutionException extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        private ContactResolutionException(String message) {
            super(message);
        }
    }

    /** Temporary force and torque additions that must be removed after one integration segment. */
    static final class PreparedLoads implements AutoCloseable {
        private final List<PreparedLoad> loads;
        private boolean closed;

        private PreparedLoads(List<PreparedLoad> loads) {
            this.loads = loads;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            for (PreparedLoad load : loads) {
                Vec2 accumulated = load.body().getAccumulatedForceRef();
                accumulated.x = load.forceBefore().x;
                accumulated.y = load.forceBefore().y;
                load.body().setAccumulatedTorque(load.torqueBefore());
            }
            closed = true;
        }
    }

    private record PreparedLoad(PhysicalBody body, Vec2 forceBefore, double torqueBefore) { }
    private record BodyMotion(PhysicalBody body, Vec2 velocity, double angularVelocity) { }

    private static final class LoadAccumulator {
        private double x;
        private double y;
        private double torque;
    }

    private static final class ConstraintRow {
        private final RigidCollisionDetector.Contact contact;
        private final double axisX;
        private final double axisY;
        private final double baseValue;
        private double lambda;
        private ConstraintRow tangentPartner;
        private ConstraintRow normalPartner;
        private double frictionCoefficient;
        private double supportImpulse;

        private ConstraintRow(RigidCollisionDetector.Contact contact, double axisX, double axisY, double baseValue) {
            this.contact = contact;
            this.axisX = axisX;
            this.axisY = axisY;
            this.baseValue = baseValue;
        }

        private RigidCollisionDetector.Contact contact() { return contact; }
        private double axisX() { return axisX; }
        private double axisY() { return axisY; }
        private double baseValue() { return baseValue; }
        private double lambda() { return lambda; }
        private void setLambda(double lambda) { this.lambda = lambda; }
        private ConstraintRow tangentPartner() { return tangentPartner; }
        private ConstraintRow normalPartner() { return normalPartner; }
        private double frictionCoefficient() { return frictionCoefficient; }
        private double supportImpulse() { return supportImpulse; }
        private void setTangentPartner(ConstraintRow tangent, double friction) { tangentPartner = tangent; frictionCoefficient = friction; }
        private void setNormalPartner(ConstraintRow normal, double friction) { normalPartner = normal; frictionCoefficient = friction; }
        private void setSupportImpulse(double supportImpulse) { this.supportImpulse = supportImpulse; }
    }
}
