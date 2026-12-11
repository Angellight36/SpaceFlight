package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Enforces persistent rigid support with Coulomb friction and no geometric deformation. */
final class RigidContactSolver {
    private static final int MAX_POSITION_ITERATIONS = 128;
    private static final int MAX_CONSTRAINT_ITERATIONS = 1024;
    private static final double POSITION_RELAXATION = 0.8;
    // Over-relaxes the coupled pose solve to avoid slow alternating corrections between opposed contacts.
    private static final double POSITION_SOLVER_RELAXATION = 1.4;
    private static final double CONSTRAINT_RELAXATION = 1.9;
    private static final double FRICTION_RELAXATION = 0.8;
    private static final double NORMAL_SPEED_TOLERANCE = 1e-9;
    private static final double STATIC_SPEED_TOLERANCE = 0.05;
    private static final double ACCELERATION_TOLERANCE = 1e-10;
    private static final double FACE_NORMAL_TOLERANCE = 1e-8;
    private static final RigidContactTrace.Reaction NO_REACTION = new RigidContactTrace.Reaction(0, 0);
    private final RigidCollisionWork work;
    private final RigidCollisionDetector detector;
    private RigidCollisionDetector traceDetector;
    private Map<RigidCollisionDetector.BodyPair, Vec2> latestSupportForces = Map.of();
    private Map<RigidCollisionDetector.BodyPair, RigidContactTrace.Reaction> latestSupportReactions = Map.of();
    private Map<PhysicalBody, ExternalLoad> traceExternalLoads = Map.of();
    private RigidContactTrace trace;
    private RigidContactTrace.Context diagnosticContext;
    private int forceFirstIterations;
    private double forceFirstResidual;
    private int velocityIterations;
    private double velocityResidual;
    private int forceFinalIterations;
    private double forceFinalResidual;
    private int overlapIterations;
    private double overlapResidual;

    RigidContactSolver(RigidCollisionWork work) {
        this.work = Objects.requireNonNull(work, "work");
        detector = new RigidCollisionDetector(work);
    }

    void setDiagnosticTrace(RigidContactTrace trace) {
        this.trace = trace;
        traceDetector = trace == null ? null : new RigidCollisionDetector();
    }

    void setDiagnosticContext(RigidContactTrace.Context diagnosticContext) {
        this.diagnosticContext = diagnosticContext;
    }

    RigidContactTrace.Reaction reactionFor(RigidCollisionDetector.Contact contact) {
        return latestSupportReactions.getOrDefault(pair(contact), NO_REACTION);
    }

    /** Captures current rigid contacts and the support force solved in the latest trajectory segment. */
    Map<Long, CollisionSnapshot> captureDiagnostics(PhysicsRegistry registry) {
        List<RigidCollisionDetector.Contact> contacts = new RigidCollisionDetector().contactsAtCurrentState(registry);
        Map<Long, List<CollisionSnapshot.Contact>> contactsByBody = new HashMap<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            Vec2 forceOnB = latestSupportForces.get(new RigidCollisionDetector.BodyPair(contact.a(), contact.b()));
            if (forceOnB == null) {
                forceOnB = new Vec2(0, 0);
            }
            addDiagnosticContact(contactsByBody, contact, contact.a(), true, -forceOnB.x, -forceOnB.y);
            addDiagnosticContact(contactsByBody, contact, contact.b(), false, forceOnB.x, forceOnB.y);
        }

        Map<Long, CollisionSnapshot> snapshots = new HashMap<>();
        for (PhysicalBody body : registry.bodies) {
            Collider collider = body.getCollider();
            if (collider == null) {
                continue;
            }
            Vec2 velocity = body.getVelocity();
            double energy = 0.5 * body.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y) + 0.5 * body.getMomentOfInertia() * body.getAngularVelocity() * body.getAngularVelocity();
            OptionalDouble kineticEnergy = Double.isFinite(energy) ? OptionalDouble.of(Math.max(0, energy)) : OptionalDouble.empty();
            snapshots.put(body.getID(), new CollisionSnapshot(collider.getRadius(), kineticEnergy, contactsByBody.getOrDefault(body.getID(), List.of())));
        }
        return Map.copyOf(snapshots);
    }

    /** Adds one mirrored contact record whose force and normal point outward from its owner. */
    private static void addDiagnosticContact(Map<Long, List<CollisionSnapshot.Contact>> contactsByBody, RigidCollisionDetector.Contact contact, PhysicalBody owner, boolean sideA, double forceX, double forceY) {
        Vec2 position = owner.getPosition();
        SnapshotVector point = new SnapshotVector(contact.pointX() - position.x, contact.pointY() - position.y);
        double normalSign = sideA ? 1 : -1;
        SnapshotVector normal = new SnapshotVector(normalSign * contact.normalX(), normalSign * contact.normalY());
        SnapshotVector force = new SnapshotVector(forceX, forceY);
        long other = (sideA ? contact.b() : contact.a()).getID();
        CollisionSnapshot.Contact snapshot = new CollisionSnapshot.Contact(other, point, normal, force);
        List<CollisionSnapshot.Contact> values = contactsByBody.get(owner.getID());
        if (values == null) {
            values = new ArrayList<>();
            contactsByBody.put(owner.getID(), values);
        }
        values.add(snapshot);
    }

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

        forceFirstIterations = velocityIterations = forceFinalIterations = overlapIterations = 0;
        forceFirstResidual = velocityResidual = forceFinalResidual = overlapResidual = 0;
        traceExternalLoads = trace == null ? Map.of() : captureExternalLoads(registry);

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
        solveForces(supportRows, ForcePass.FIRST);
        applyVelocityConstraints(registry, contacts, supportRows, segmentDuration);

        contacts = detector.contactsAtCurrentState(registry);
        persistentPairs.retainAll(pairs(contacts));
        contacts = contactsAtRestingNormalSpeed(persistentContacts(contacts, persistentPairs));
        List<ConstraintRow> rows = accelerationRows(contacts);
        solveForces(rows, ForcePass.FINAL);
        PreparedLoads prepared = applyReactionForces(registry, rows, segmentDuration);
        recordPreparedContacts(contacts, segmentDuration);
        return prepared;
    }

    /**
     * Predicts the support at the end of the existing sweep using its frozen trajectories.
     * Only a supported circle and face that stay continuous throughout the step are eligible.
     * Neither this prediction nor its optional force solve writes body state.
     */
    EndpointCorrection endpointCorrection(PhysicsRegistry registry, PreparedLoads start, double seconds) {
        if (start.rows.isEmpty()) return null;
        List<ConstraintRow> endpointRows = new ArrayList<>(start.rows.size());
        for (ConstraintRow normal : start.rows) {
            if (normal.normalPartner() != null) continue;
            if (!allowsEndpointCorrection(normal)) return null;
            RigidCollisionDetector.Contact contact = normal.contact();
            PhysicalBody a = contact.a();
            PhysicalBody b = contact.b();
            MotionTrajectory motionA = MotionTrajectory.capture(a);
            MotionTrajectory motionB = MotionTrajectory.capture(b);
            MotionTrajectory.State endA = motionA.at(seconds);
            MotionTrajectory.State endB = motionB.at(seconds);
            work.trajectoryCheck();
            EndpointContact end = continuousFaceEndpoint(normal, motionA.at(0), motionB.at(0), endA, endB, seconds, detector.spatialTolerance(a, b));
            if (end == null) return null;

            Vec2 accelerationA = endpointPointAcceleration(a, endA, end.armA(), start.reactions.get(a));
            Vec2 accelerationB = endpointPointAcceleration(b, endB, end.armB(), start.reactions.get(b));
            double tangentSpeed = relativeTangentSpeed(endA, end.armA(), endB, end.armB(), end.nx(), end.ny());
            ConstraintRow endpointNormal = addAccelerationRows(endpointRows, contact, end.armA(), end.armB(), end.nx(), end.ny(), accelerationB.x - accelerationA.x, accelerationB.y - accelerationA.y, tangentSpeed);
            endpointNormal.setLambda(normal.lambda());
            if (endpointNormal.tangentPartner() != null) {
                if (endpointNormal.tangentPartner().isKinetic()) return null;
                endpointNormal.tangentPartner().setLambda(normal.tangentPartner().lambda());
            }
        }
        if (!solveForces(endpointRows, ForcePass.ENDPOINT)) return null;
        for (ConstraintRow row : endpointRows) {
            if (row.normalPartner() == null && !allowsEndpointCorrection(row)) return null;
        }
        IdentityHashMap<PhysicalBody, LoadAccumulator> impulses = emptyLoads(registry);
        IdentityHashMap<PhysicalBody, StructuralLoadAccumulator> structural = new IdentityHashMap<>();
        addEndpointSample(start.rows, impulses, structural, -seconds / 2);
        addEndpointSample(endpointRows, impulses, structural, seconds / 2);
        return new EndpointCorrection(impulses, structuralLoadSnapshots(structural));
    }

    private static boolean allowsEndpointCorrection(ConstraintRow normal) {
        ConstraintRow tangent = normal.tangentPartner();
        return normal.lambda() > 0 && (tangent == null || !tangent.isKinetic());
    }

    private static void addEndpointSample(List<ConstraintRow> rows, IdentityHashMap<PhysicalBody, LoadAccumulator> impulses, IdentityHashMap<PhysicalBody, StructuralLoadAccumulator> structural, double impulseSeconds) {
        for (ConstraintRow row : rows) {
            if (row.lambda() == 0) continue;
            accumulateContactLoad(impulses, row, impulseSeconds * row.lambda());
            accumulateStructuralMagnitude(structural, row, row.lambda() / 2);
        }
    }

    private static double relativeTangentSpeed(MotionTrajectory.State a, Vec2 armA, MotionTrajectory.State b, Vec2 armB, double nx, double ny) {
        double vx = b.velocityX() - a.velocityX() + a.angularVelocity() * armA.y - b.angularVelocity() * armB.y;
        double vy = b.velocityY() - a.velocityY() - a.angularVelocity() * armA.x + b.angularVelocity() * armB.x;
        return -ny * vx + nx * vy;
    }

    /** Removes the start reaction from the frozen acceleration before solving for its endpoint replacement. */
    private static Vec2 endpointPointAcceleration(PhysicalBody body, MotionTrajectory.State state, Vec2 arm, LoadAccumulator initialReaction) {
        double alpha = state.angularAcceleration() - initialReaction.torque / body.getMomentOfInertia();
        double omegaSquared = state.angularVelocity() * state.angularVelocity();
        double ax = state.accelerationX() - initialReaction.x / body.getMass() - alpha * arm.y - omegaSquared * arm.x;
        double ay = state.accelerationY() - initialReaction.y / body.getMass() + alpha * arm.x - omegaSquared * arm.y;
        return new Vec2(ax, ay);
    }

    /**
     * Certifies that the circle center keeps projecting inside the same polygon edge and
     * that the gap stays within support tolerance throughout the frozen drift.
     */
    private static EndpointContact continuousFaceEndpoint(ConstraintRow start, MotionTrajectory.State startA, MotionTrajectory.State startB, MotionTrajectory.State endA, MotionTrajectory.State endB, double h, double tolerance) {
        RigidCollisionDetector.Contact contact = start.contact();
        boolean circleIsA = contact.a().getCollider().getGeometry() instanceof Circle;
        PhysicalBody circleBody = circleIsA ? contact.a() : contact.b();
        PhysicalBody faceBody = circleIsA ? contact.b() : contact.a();
        if (!(circleBody.getCollider().getGeometry() instanceof Circle circle) || circle.radius() <= tolerance) return null;
        Point circleCenter = circleBody.getCenterOfMass();
        if (circleCenter.x() != 0 || circleCenter.y() != 0) return null;
        var geometry = faceBody.getCollider().getGeometry();
        List<Point> vertices;
        if (geometry instanceof OrientedBox box) vertices = box.vertices();
        else if (geometry instanceof ConvexPolygon polygon) vertices = polygon.vertices();
        else return null;

        MotionTrajectory.State circleStart = circleIsA ? startA : startB;
        MotionTrajectory.State faceStart = circleIsA ? startB : startA;
        MotionTrajectory.State circleEnd = circleIsA ? endA : endB;
        MotionTrajectory.State faceEnd = circleIsA ? endB : endA;
        double normalSign = circleIsA ? -1 : 1;
        double faceCos = Math.cos(faceStart.heading());
        double faceSin = Math.sin(faceStart.heading());
        double localNX = normalSign * (faceCos * contact.normalX() + faceSin * contact.normalY());
        double localNY = normalSign * (faceCos * contact.normalY() - faceSin * contact.normalX());
        Point faceCenter = faceBody.getCenterOfMass();
        double dx = circleStart.x() - faceStart.x();
        double dy = circleStart.y() - faceStart.y();
        double localX = faceCos * dx + faceSin * dy + faceCenter.x();
        double localY = faceCos * dy - faceSin * dx + faceCenter.y();

        double relativeSpeed = Math.hypot(circleStart.velocityX() - faceStart.velocityX(), circleStart.velocityY() - faceStart.velocityY());
        double relativeAcceleration = Math.hypot(circleStart.accelerationX() - faceStart.accelerationX(), circleStart.accelerationY() - faceStart.accelerationY());
        double travel = h * (relativeSpeed + h * relativeAcceleration / 2);
        double span = Math.hypot(dx, dy) + travel;
        double alpha = Math.abs(faceStart.angularAcceleration());
        double omega = Math.abs(faceStart.angularVelocity()) + h * alpha;
        double speedBound = relativeSpeed + h * relativeAcceleration;
        double witnessTravel = travel + h * omega * span;
        for (int i = 0; i < vertices.size(); i++) {
            Point first = vertices.get(i);
            Point second = vertices.get((i + 1) % vertices.size());
            double length = Math.hypot(second.x() - first.x(), second.y() - first.y());
            double tx = (second.x() - first.x()) / length;
            double ty = (second.y() - first.y()) / length;
            if (Math.abs(ty - localNX) > FACE_NORMAL_TOLERANCE || Math.abs(-tx - localNY) > FACE_NORMAL_TOLERANCE) continue;
            double along = (localX - first.x()) * tx + (localY - first.y()) * ty;
            if (!(along > witnessTravel && length - along > witnessTravel)) continue;

            double endCos = Math.cos(faceEnd.heading());
            double endSin = Math.sin(faceEnd.heading());
            double nx = endCos * ty + endSin * tx;
            double ny = endSin * ty - endCos * tx;
            double endX = circleEnd.x() - faceEnd.x();
            double endY = circleEnd.y() - faceEnd.y();
            double faceOffset = ty * (first.x() - faceCenter.x()) - tx * (first.y() - faceCenter.y());
            double gap = nx * endX + ny * endY - faceOffset - circle.radius();
            double startingGap = (localX - first.x()) * ty - (localY - first.y()) * tx - circle.radius();
            double startArm = (first.x() - faceCenter.x()) * tx + (first.y() - faceCenter.y()) * ty;
            double tangentBound = Math.max(Math.abs(startArm), Math.abs(startArm + length));
            // Bound the deviation of the rotating-plane gap from linear interpolation at the endpoints.
            double curvature = relativeAcceleration + 2 * omega * speedBound + alpha * tangentBound + omega * omega * span;
            double maxGap = Math.max(Math.abs(startingGap), Math.abs(gap)) + curvature * h * h / 8;
            if (!(maxGap <= tolerance)) return null;

            if (start.tangentPartner() != null) {
                // The common witness stays on the face. Bound the change in its slip
                // speed using the two normal arms and the rotation of the tangent.
                double circleAlpha = Math.abs(circleStart.angularAcceleration());
                double circleOmega = Math.abs(circleStart.angularVelocity()) + h * circleAlpha;
                double gapRate = speedBound + omega * tangentBound;
                double slipAcceleration = relativeAcceleration + omega * speedBound + circleAlpha * (circle.radius() + maxGap / 2)
                        + alpha * (Math.abs(faceOffset) + maxGap / 2) + (circleOmega + omega) * gapRate / 2;
                double slip = relativeTangentSpeed(startA, start.armA, startB, start.armB, contact.normalX(), contact.normalY());
                if (!(Math.abs(slip) + h * slipAcceleration <= STATIC_SPEED_TOLERANCE)) return null;
            }

            double witnessRadius = circle.radius() + gap / 2;
            Vec2 circleArm = new Vec2(-nx * witnessRadius, -ny * witnessRadius);
            Vec2 faceArm = new Vec2(endX + circleArm.x, endY + circleArm.y);
            return new EndpointContact(circleIsA ? circleArm : faceArm, circleIsA ? faceArm : circleArm, normalSign * nx, normalSign * ny);
        }
        return null;
    }

    private static Map<PhysicalBody, ExternalLoad> captureExternalLoads(PhysicsRegistry registry) {
        IdentityHashMap<PhysicalBody, ExternalLoad> loads = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            Vec2 force = body.getAccumulatedForceRef();
            loads.put(body, new ExternalLoad(force.x, force.y, body.getAccumulatedTorque()));
        }
        return loads;
    }

    private void recordPreparedContacts(List<RigidCollisionDetector.Contact> contacts, double segmentDuration) {
        if (trace == null || diagnosticContext == null || !diagnosticContext.sampleContact()) {
            return;
        }
        RigidContactTrace.SolverStats stats = traceStats();
        for (RigidCollisionDetector.Contact contact : contacts) {
            ExternalLoad loadA = traceExternalLoads.getOrDefault(contact.a(), ExternalLoad.ZERO);
            ExternalLoad loadB = traceExternalLoads.getOrDefault(contact.b(), ExternalLoad.ZERO);
            RigidContactTrace.Reaction reaction = reactionFor(contact);
            trace.record("CONTACT", diagnosticContext, contact, traceDetector.spatialTolerance(contact.a(), contact.b()), RigidContactTrace.capture(contact.a(), loadA.forceX(), loadA.forceY(), loadA.torque()), RigidContactTrace.capture(contact.b(), loadB.forceX(), loadB.forceY(), loadB.torque()), stats, reaction.normal(), reaction.friction(), Double.NaN, null, null, contact.separation(), contact.separation(), segmentDuration, "external loads before support reactions");
        }
    }

    private RigidContactTrace.SolverStats traceStats() {
        return new RigidContactTrace.SolverStats(forceFirstIterations, forceFirstResidual, velocityIterations, velocityResidual, forceFinalIterations, forceFinalResidual, overlapIterations, overlapResidual);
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
    private void applyVelocityConstraints(PhysicsRegistry registry, List<RigidCollisionDetector.Contact> contacts, List<ConstraintRow> supportRows, double segmentDuration) {
        List<ConstraintRow> rows = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            ConstraintRow support = normalRowFor(supportRows, contact);
            ConstraintRow normal = new ConstraintRow(contact, contact.normalX(), contact.normalY(), contact.normalSpeed());
            if (support != null && support.tangentPartner() != null && !support.tangentPartner().isKinetic()) {
                Vec2 armA = arm(contact, contact.a());
                Vec2 armB = arm(contact, contact.b());
                double tangentSpeed = relativePointVelocity(contact, armA, armB, -contact.normalY(), contact.normalX());
                if (Math.abs(tangentSpeed) <= STATIC_SPEED_TOLERANCE) {
                    double friction = support.tangentPartner().staticCoefficient();
                    ConstraintRow tangent = new ConstraintRow(contact, -contact.normalY(), contact.normalX(), tangentSpeed);
                    normal.setTangentPartner(tangent);
                    normal.setSupportImpulse(Math.max(0, support.lambda()) * segmentDuration);
                    tangent.setNormalPartner(normal, friction, 0, false, 0);
                    tangent.setSupportImpulse(support.tangentPartner().lambda() * segmentDuration);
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
    private void solveVelocities(List<ConstraintRow> rows) {
        double[][] matrix = inverseMassMatrix(rows);
        double relaxation = frictionRelaxation(rows);
        double residual = 0;
        for (int iteration = 0; iteration < MAX_CONSTRAINT_ITERATIONS; iteration++) {
            velocityIterations = iteration + 1;
            work.constraintIteration();
            if (hasFrictionRows(rows)) {
                work.frictionIteration();
            }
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
            residual = maximumVelocityViolation(rows, matrix);
            velocityResidual = residual;
            if (residual <= NORMAL_SPEED_TOLERANCE) {
                return;
            }
        }
        residual = maximumVelocityViolation(rows, matrix);
        velocityResidual = residual;
        if (residual > NORMAL_SPEED_TOLERANCE * 8) {
            work.convergenceFailure();
            throw new CollisionResolutionException("Persistent contact velocity constraints did not converge; residual=" + residual);
        }
    }

    /** Returns whether one of the contact rows has a Coulomb tangent constraint. */
    private static boolean hasFrictionRows(List<ConstraintRow> rows) {
        for (ConstraintRow row : rows) {
            if (row.normalPartner() != null || row.tangentPartner() != null) {
                return true;
            }
        }
        return false;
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
                    violation = 0;
                } else if (row.lambda() <= -bound + limitTolerance) {
                    violation = 0;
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
        IdentityHashMap<PhysicalBody, LoadAccumulator> impulses = emptyLoads(registry);
        for (ConstraintRow row : rows) {
            double magnitude = row.lambda();
            if (magnitude == 0) {
                continue;
            }
            accumulateContactLoad(impulses, row, magnitude);
        }
        applyImpulses(registry, impulses);
    }

    private static void applyImpulses(PhysicsRegistry registry, IdentityHashMap<PhysicalBody, LoadAccumulator> impulses) {
        List<BodyMotion> motions = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) {
            LoadAccumulator impulse = impulses.get(body);
            Vec2 velocity = body.getVelocity();
            motions.add(new BodyMotion(body, new Vec2(velocity.x + impulse.x / body.getMass(), velocity.y + impulse.y / body.getMass()), body.getAngularVelocity() + impulse.torque / body.getMomentOfInertia()));
        }
        commitMotionsParentFirst(motions);
    }

    /** Projects deep overlap through center translation and rotation without altering velocity. */
    private void correctOverlaps(PhysicsRegistry registry, Set<RigidCollisionDetector.BodyPair> persistentPairs) {
        for (int iteration = 0; iteration < MAX_POSITION_ITERATIONS; iteration++) {
            List<RigidCollisionDetector.Contact> contacts = detector.contactsAtCurrentState(registry);
            List<ConstraintRow> rows = new ArrayList<>();
            List<Double> tolerances = new ArrayList<>();
            List<Double> traceTolerances = trace == null ? null : new ArrayList<>();
            for (RigidCollisionDetector.Contact contact : contacts) {
                double tolerance = detector.spatialTolerance(contact.a(), contact.b());
                double penetration = -contact.separation() - tolerance;
                if (penetration <= 0) {
                    continue;
                }
                persistentPairs.add(pair(contact));
                rows.add(new ConstraintRow(contact, contact.normalX(), contact.normalY(), -POSITION_RELAXATION * penetration));
                tolerances.add(tolerance * 0.1);
                if (traceTolerances != null) {
                    traceTolerances.add(tolerance);
                }
            }
            if (rows.isEmpty()) {
                return;
            }

            solveOverlapRows(rows, inverseMassMatrix(rows), tolerances);
            IdentityHashMap<PhysicalBody, Vec2> currentPositions = new IdentityHashMap<>();
            IdentityHashMap<PhysicalBody, Vec2> correctedPositions = new IdentityHashMap<>();
            IdentityHashMap<PhysicalBody, Double> correctedHeadings = new IdentityHashMap<>();
            IdentityHashMap<PhysicalBody, Double> currentHeadings = trace == null ? null : new IdentityHashMap<>();
            for (PhysicalBody body : registry.bodies) {
                Vec2 position = body.getPosition();
                currentPositions.put(body, position);
                correctedPositions.put(body, new Vec2(position));
                correctedHeadings.put(body, body.getHeading().getTheta());
                if (currentHeadings != null) {
                    currentHeadings.put(body, body.getHeading().getTheta());
                }
            }
            for (ConstraintRow row : rows) {
                double correctionImpulse = row.lambda();
                if (correctionImpulse <= 0) {
                    continue;
                }
                RigidCollisionDetector.Contact contact = row.contact();
                PhysicalBody bodyA = contact.a();
                PhysicalBody bodyB = contact.b();
                double inverseMassA = 1 / bodyA.getMass();
                double inverseMassB = 1 / bodyB.getMass();
                double inverseInertiaA = 1 / bodyA.getMomentOfInertia();
                double inverseInertiaB = 1 / bodyB.getMomentOfInertia();
                Vec2 currentA = currentPositions.get(bodyA);
                Vec2 currentB = currentPositions.get(bodyB);
                double armAX = contact.pointX() - currentA.x;
                double armAY = contact.pointY() - currentA.y;
                double armBX = contact.pointX() - currentB.x;
                double armBY = contact.pointY() - currentB.y;
                double angularArmA = armAX * row.axisY() - armAY * row.axisX();
                double angularArmB = armBX * row.axisY() - armBY * row.axisX();
                Vec2 positionA = correctedPositions.get(bodyA);
                Vec2 positionB = correctedPositions.get(bodyB);
                positionA.x -= row.axisX() * correctionImpulse * inverseMassA;
                positionA.y -= row.axisY() * correctionImpulse * inverseMassA;
                positionB.x += row.axisX() * correctionImpulse * inverseMassB;
                positionB.y += row.axisY() * correctionImpulse * inverseMassB;
                correctedHeadings.put(bodyA, correctedHeadings.get(bodyA) - angularArmA * correctionImpulse * inverseInertiaA);
                correctedHeadings.put(bodyB, correctedHeadings.get(bodyB) + angularArmB * correctionImpulse * inverseInertiaB);
                work.overlapCorrection();
            }
            commitPosesParentFirst(registry, correctedPositions, correctedHeadings);
            if (trace != null && diagnosticContext != null) {
                for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                    ConstraintRow row = rows.get(rowIndex);
                    if (row.lambda() <= 0) {
                        continue;
                    }
                    RigidCollisionDetector.Contact contact = row.contact();
                    RigidCollisionDetector.Contact after = traceDetector.contactAtCurrentState(contact.a(), contact.b());
                    Vec2 beforeA = currentPositions.get(contact.a());
                    Vec2 beforeB = currentPositions.get(contact.b());
                    Vec2 afterA = contact.a().getPosition();
                    Vec2 afterB = contact.b().getPosition();
                    ExternalLoad loadA = traceExternalLoads.getOrDefault(contact.a(), ExternalLoad.ZERO);
                    ExternalLoad loadB = traceExternalLoads.getOrDefault(contact.b(), ExternalLoad.ZERO);
                    RigidContactTrace.PoseDelta deltaA = new RigidContactTrace.PoseDelta(afterA.x - beforeA.x, afterA.y - beforeA.y, correctedHeadings.get(contact.a()) - currentHeadings.get(contact.a()));
                    RigidContactTrace.PoseDelta deltaB = new RigidContactTrace.PoseDelta(afterB.x - beforeB.x, afterB.y - beforeB.y, correctedHeadings.get(contact.b()) - currentHeadings.get(contact.b()));
                    RigidContactTrace.SolverStats stats = traceStats();
                    trace.record("OVERLAP", diagnosticContext, contact, traceTolerances.get(rowIndex), RigidContactTrace.capture(contact.a(), loadA.forceX(), loadA.forceY(), loadA.torque()), RigidContactTrace.capture(contact.b(), loadB.forceX(), loadB.forceY(), loadB.torque()), stats, 0, 0, row.lambda(), deltaA, deltaB, contact.separation(), after == null ? Double.NaN : after.separation(), 0, "pose projection; velocities are unchanged");
                }
            }
        }

        for (RigidCollisionDetector.Contact contact : detector.contactsAtCurrentState(registry)) {
            double tolerance = detector.spatialTolerance(contact.a(), contact.b());
            if (contact.separation() < -8 * tolerance) {
                work.convergenceFailure();
                throw new CollisionResolutionException("Overlapping contact correction did not converge for pair " + contact.a().getID() + "/" + contact.b().getID() + "; separation=" + contact.separation() + "; tolerance=" + tolerance + "; " + describeBody(contact.a()) + "; " + describeBody(contact.b()) + "; overlaps=" + describeOverlaps(detector.contactsAtCurrentState(registry)));
            }
        }
    }

    /** Solves coupled unilateral pose corrections so one body can move out of conflicting contacts. */
    private void solveOverlapRows(List<ConstraintRow> rows, double[][] matrix, List<Double> tolerances) {
        for (int iteration = 0; iteration < MAX_POSITION_ITERATIONS; iteration++) {
            overlapIterations++;
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                ConstraintRow row = rows.get(rowIndex);
                double diagonal = matrix[rowIndex][rowIndex];
                if (!Double.isFinite(diagonal) || diagonal <= 0) {
                    work.convergenceFailure();
                    throw new CollisionResolutionException("Overlapping contact has no finite effective mass");
                }
                double residual = row.baseValue();
                for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                    residual += matrix[rowIndex][otherIndex] * rows.get(otherIndex).lambda();
                }
                if (!Double.isFinite(residual)) {
                    work.convergenceFailure();
                    throw new CollisionResolutionException("Overlapping contact correction produced a non-finite residual");
                }
                double next = Math.max(0, row.lambda() - POSITION_SOLVER_RELAXATION * residual / diagonal);
                if (!Double.isFinite(next)) {
                    work.convergenceFailure();
                    throw new CollisionResolutionException("Overlapping contact correction produced a non-finite pose change");
                }
                row.setLambda(next);
            }
            overlapResidual = maximumOverlapCorrectionViolation(rows, matrix, tolerances);
            if (overlapResidual == 0) {
                return;
            }
        }
        work.convergenceFailure();
        overlapResidual = maximumOverlapCorrectionViolation(rows, matrix, tolerances);
        throw new CollisionResolutionException("Coupled overlapping-contact correction did not converge; residual=" + overlapResidual);
    }

    /** Checks all coupled pose constraints against their scale-aware positional tolerances. */
    private static double maximumOverlapCorrectionViolation(List<ConstraintRow> rows, double[][] matrix, List<Double> tolerances) {
        double maximum = 0;
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            ConstraintRow row = rows.get(rowIndex);
            double residual = row.baseValue();
            for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                residual += matrix[rowIndex][otherIndex] * rows.get(otherIndex).lambda();
            }
            if (!Double.isFinite(residual)) {
                return Double.POSITIVE_INFINITY;
            }
            double violation = row.lambda() > 0 ? Math.abs(residual) : Math.max(0, -residual);
            if (!Double.isFinite(violation)) {
                return Double.POSITIVE_INFINITY;
            }
            double threshold = tolerances.get(rowIndex);
            if (violation > threshold) {
                maximum = Math.max(maximum, violation - threshold);
            }
        }
        return maximum;
    }

    /** Summarizes a body's inertial state and owning frame for a rare solver convergence report. */
    private static String describeBody(PhysicalBody body) {
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        return "body " + body.getID() + "[mass=" + body.getMass() + ", frame=" + body.getReferenceFrame().getOwnerID() + ", position=" + position + ", velocity=" + velocity + ", heading=" + body.getHeading().getTheta() + ", angularVelocity=" + body.getAngularVelocity() + "]";
    }

    /** Lists simultaneous overlap constraints that may be geometrically incompatible. */
    private static String describeOverlaps(List<RigidCollisionDetector.Contact> contacts) {
        StringBuilder description = new StringBuilder("[");
        boolean first = true;
        for (RigidCollisionDetector.Contact contact : contacts) {
            if (contact.separation() >= 0) {
                continue;
            }
            if (!first) {
                description.append(", ");
            }
            first = false;
            description.append(contact.a().getID()).append('/').append(contact.b().getID()).append(" separation=").append(contact.separation());
        }
        return description.append(']').toString();
    }

    /** Captures and commits corrected world poses parent-first so frame changes do not displace bodies. */
    private static void commitPosesParentFirst(PhysicsRegistry registry, IdentityHashMap<PhysicalBody, Vec2> positions, IdentityHashMap<PhysicalBody, Double> headings) {
        List<PhysicalBody> bodies = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) {
            bodies.add(body);
        }
        sortParentFirst(bodies);
        for (PhysicalBody body : bodies) {
            Vec2 position = positions.get(body);
            body.setPosition(position.x, position.y);
            Angle2D heading = new Angle2D();
            heading.setAngle(headings.get(body));
            body.setHeading(heading);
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

    /** Builds normal support and a static or kinetic Coulomb row for each frictional contact. */
    private static List<ConstraintRow> accelerationRows(List<RigidCollisionDetector.Contact> contacts) {
        List<ConstraintRow> rows = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            Vec2 armA = arm(contact, contact.a());
            Vec2 armB = arm(contact, contact.b());
            Vec2 accelerationA = pointAcceleration(contact.a(), armA);
            Vec2 accelerationB = pointAcceleration(contact.b(), armB);
            double tangentSpeed = relativePointVelocity(contact, armA, armB, -contact.normalY(), contact.normalX());
            addAccelerationRows(rows, contact, armA, armB, contact.normalX(), contact.normalY(), accelerationB.x - accelerationA.x, accelerationB.y - accelerationA.y, tangentSpeed);
        }
        return rows;
    }

    private static ConstraintRow addAccelerationRows(List<ConstraintRow> rows, RigidCollisionDetector.Contact contact, Vec2 armA, Vec2 armB, double nx, double ny, double relativeX, double relativeY, double tangentSpeed) {
        ConstraintRow normal = new ConstraintRow(contact, armA, armB, nx, ny, relativeX * nx + relativeY * ny);
        rows.add(normal);
        double staticCoefficient = combinedFriction(contact, true);
        double kineticCoefficient = combinedFriction(contact, false);
        if (staticCoefficient > 0 || kineticCoefficient > 0) {
            ConstraintRow tangent = new ConstraintRow(contact, armA, armB, -ny, nx, relativeX * -ny + relativeY * nx);
            boolean kinetic = Math.abs(tangentSpeed) > STATIC_SPEED_TOLERANCE;
            normal.setTangentPartner(tangent);
            tangent.setNormalPartner(normal, staticCoefficient, kineticCoefficient, kinetic, kinetic ? Math.signum(tangentSpeed) : 0);
            rows.add(tangent);
        }
        return normal;
    }

    /** Combines a collider friction pair by geometric mean, matching the material convention. */
    private static double combinedFriction(RigidCollisionDetector.Contact contact, boolean useStatic) {
        double frictionA = useStatic ? contact.a().getCollider().getStaticFriction() : contact.a().getCollider().getKineticFriction();
        double frictionB = useStatic ? contact.b().getCollider().getStaticFriction() : contact.b().getCollider().getKineticFriction();
        double combined = Math.sqrt(frictionA) * Math.sqrt(frictionB);
        if (!Double.isFinite(combined)) {
            throw new CollisionResolutionException("Friction coefficient is outside the supported numeric range");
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

    /** Solves unilateral normal and Coulomb-bounded tangent support with projected Gauss-Seidel iterations. */
    private boolean solveForces(List<ConstraintRow> rows, ForcePass pass) {
        double[][] matrix = inverseMassMatrix(rows);
        double relaxation = frictionRelaxation(rows);
        boolean friction = hasFrictionRows(rows);
        for (int iteration = 0; iteration < MAX_CONSTRAINT_ITERATIONS; iteration++) {
            int iterations = iteration + 1;
            work.constraintIteration();
            if (friction) {
                work.frictionIteration();
            }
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
                        updateTangentLoad(row.tangentPartner(), row.lambda());
                    }
                } else if (row.isKinetic()) {
                    updateKineticLoad(row);
                } else {
                    double bound = row.staticCoefficient() * row.normalPartner().lambda();
                    row.setLambda(Math.max(-bound, Math.min(bound, next)));
                }
            }
            transitionSaturatedStaticRows(rows, matrix);
            double residual = maximumAccelerationViolation(rows, matrix);
            if (residual <= ACCELERATION_TOLERANCE) {
                if (pass != ForcePass.ENDPOINT) storeForceStats(pass == ForcePass.FINAL, iterations, residual);
                return true;
            }
            if (iteration == MAX_CONSTRAINT_ITERATIONS - 1) {
                if (pass == ForcePass.ENDPOINT) return false;
                work.convergenceFailure();
                storeForceStats(pass == ForcePass.FINAL, iterations, residual);
                throw new CollisionResolutionException("Persistent contact force constraints did not converge; residual=" + residual);
            }
        }
        return false;
    }

    private void storeForceStats(boolean finalPass, int iterations, double residual) {
        if (finalPass) {
            forceFinalIterations = iterations;
            forceFinalResidual = residual;
        } else {
            forceFirstIterations = iterations;
            forceFirstResidual = residual;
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
                if (row.isKinetic()) {
                    continue;
                }
                double bound = row.staticCoefficient() * row.normalPartner().lambda();
                double limitTolerance = 1e-12 * Math.max(1, bound);
                if (bound <= limitTolerance) {
                    violation = 0;
                } else if (row.lambda() >= bound - limitTolerance) {
                    violation = Math.max(0, -acceleration);
                } else if (row.lambda() <= -bound + limitTolerance) {
                    violation = Math.max(0, acceleration);
                } else {
                    violation = Math.abs(acceleration);
                }
            }
            maximum = Math.max(maximum, violation);
        }
        return maximum;
    }

    /** Changes an infeasible static row to kinetic friction once it reaches the Coulomb bound. */
    private static void transitionSaturatedStaticRows(List<ConstraintRow> rows, double[][] matrix) {
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            ConstraintRow row = rows.get(rowIndex);
            if (row.normalPartner() == null || row.isKinetic()) {
                continue;
            }
            double bound = row.staticCoefficient() * row.normalPartner().lambda();
            double limitTolerance = 1e-12 * Math.max(1, bound);
            if (bound <= limitTolerance) {
                continue;
            }
            double acceleration = row.baseValue();
            for (int otherIndex = 0; otherIndex < rows.size(); otherIndex++) {
                acceleration += matrix[rowIndex][otherIndex] * rows.get(otherIndex).lambda();
            }
            boolean lowerLimitExceeded = row.lambda() <= -bound + limitTolerance && acceleration > ACCELERATION_TOLERANCE;
            boolean upperLimitExceeded = row.lambda() >= bound - limitTolerance && acceleration < -ACCELERATION_TOLERANCE;
            if (lowerLimitExceeded || upperLimitExceeded) {
                row.setKinetic(true, -Math.signum(row.lambda()));
                updateKineticLoad(row);
            }
        }
    }

    /** Recomputes dependent kinetic force from the current normal reaction estimate. */
    private static void updateKineticLoad(ConstraintRow tangent) {
        tangent.setLambda(-tangent.slipDirection() * tangent.kineticCoefficient() * tangent.normalPartner().lambda());
    }

    /** Keeps a sticking row inside its static bound or updates its kinetic force. */
    private static void updateTangentLoad(ConstraintRow tangent, double normalLoad) {
        if (tangent.isKinetic()) {
            updateKineticLoad(tangent);
        } else {
            clampTangent(tangent, normalLoad, tangent.staticCoefficient());
        }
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
    private PreparedLoads applyReactionForces(PhysicsRegistry registry, List<ConstraintRow> rows, double segmentDuration) {
        IdentityHashMap<PhysicalBody, LoadAccumulator> loads = emptyLoads(registry);
        IdentityHashMap<PhysicalBody, StructuralLoadAccumulator> structuralLoads = null;
        Map<RigidCollisionDetector.BodyPair, LoadAccumulator> pairForces = new HashMap<>();
        Map<RigidCollisionDetector.BodyPair, ReactionAccumulator> pairReactions = trace == null ? null : new HashMap<>();
        for (ConstraintRow row : rows) {
            RigidCollisionDetector.BodyPair pair = null;
            if (pairReactions != null) {
                pair = pair(row.contact());
                ReactionAccumulator reaction = pairReactions.get(pair);
                if (reaction == null) {
                    reaction = new ReactionAccumulator();
                    pairReactions.put(pair, reaction);
                }
                if (row.normalPartner() == null) {
                    reaction.normal += row.lambda();
                } else {
                    reaction.friction += row.lambda();
                }
            }
            if (row.lambda() != 0) {
                accumulateContactLoad(loads, row, row.lambda());
                if (row.contact().a().getStructuralIntegrity() != null || row.contact().b().getStructuralIntegrity() != null) {
                    if (structuralLoads == null) {
                        structuralLoads = new IdentityHashMap<>();
                    }
                    accumulateStructuralMagnitude(structuralLoads, row, row.lambda());
                }
                if (pair == null) {
                    pair = pair(row.contact());
                }
                LoadAccumulator pairForce = pairForces.get(pair);
                if (pairForce == null) {
                    pairForce = new LoadAccumulator();
                    pairForces.put(pair, pairForce);
                }
                pairForce.x += row.axisX() * row.lambda();
                pairForce.y += row.axisY() * row.lambda();
            }
        }
        Map<RigidCollisionDetector.BodyPair, Vec2> forceSnapshots = new HashMap<>();
        for (Map.Entry<RigidCollisionDetector.BodyPair, LoadAccumulator> entry : pairForces.entrySet()) {
            forceSnapshots.put(entry.getKey(), new Vec2(entry.getValue().x, entry.getValue().y));
        }
        latestSupportForces = Map.copyOf(forceSnapshots);
        if (pairReactions == null) {
            latestSupportReactions = Map.of();
        } else {
            Map<RigidCollisionDetector.BodyPair, RigidContactTrace.Reaction> reactionSnapshots = new HashMap<>();
            for (Map.Entry<RigidCollisionDetector.BodyPair, ReactionAccumulator> entry : pairReactions.entrySet()) {
                ReactionAccumulator reaction = entry.getValue();
                reactionSnapshots.put(entry.getKey(), new RigidContactTrace.Reaction(reaction.normal, reaction.friction));
            }
            latestSupportReactions = Map.copyOf(reactionSnapshots);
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
        List<StructuralLoad> damageLoads = structuralLoads == null ? List.of() : structuralLoadSnapshots(structuralLoads);
        return new PreparedLoads(prepared, nextKineticTransition(rows, segmentDuration), damageLoads, rows, loads);
    }

    /** Retains the magnitude of each solved contact row instead of allowing opposing supports to cancel. */
    private static void accumulateStructuralMagnitude(IdentityHashMap<PhysicalBody, StructuralLoadAccumulator> loads, ConstraintRow row, double magnitude) {
        double forceX = row.axisX() * magnitude;
        double forceY = row.axisY() * magnitude;
        addStructuralMagnitude(loads, row.contact().a(), row.armA, forceX, forceY);
        addStructuralMagnitude(loads, row.contact().b(), row.armB, forceX, forceY);
    }

    private static void addStructuralMagnitude(IdentityHashMap<PhysicalBody, StructuralLoadAccumulator> loads, PhysicalBody body, Vec2 arm, double forceX, double forceY) {
        if (body.getStructuralIntegrity() == null) {
            return;
        }
        StructuralLoadAccumulator load = loads.get(body);
        if (load == null) {
            load = new StructuralLoadAccumulator();
            loads.put(body, load);
        }
        load.forceMagnitude += Math.hypot(forceX, forceY);
        load.torqueMagnitude += Math.abs(arm.x * forceY - arm.y * forceX);
    }

    private static List<StructuralLoad> structuralLoadSnapshots(IdentityHashMap<PhysicalBody, StructuralLoadAccumulator> loads) {
        List<StructuralLoad> result = new ArrayList<>(loads.size());
        for (java.util.Map.Entry<PhysicalBody, StructuralLoadAccumulator> entry : loads.entrySet()) {
            StructuralLoadAccumulator load = entry.getValue();
            result.add(new StructuralLoad(entry.getKey(), load.forceMagnitude, load.torqueMagnitude, "contact reaction"));
        }
        return List.copyOf(result);
    }

    /** Finds the earliest kinetic-slip zero crossing so static capture is reconsidered at that instant. */
    private static double nextKineticTransition(List<ConstraintRow> rows, double segmentDuration) {
        double earliest = Double.POSITIVE_INFINITY;
        for (ConstraintRow row : rows) {
            if (row.normalPartner() == null || !row.isKinetic()) {
                continue;
            }
            Vec2 armA = arm(row.contact(), row.contact().a());
            Vec2 armB = arm(row.contact(), row.contact().b());
            double speed = relativePointVelocity(row.contact(), armA, armB, row.axisX(), row.axisY());
            Vec2 accelerationA = pointAcceleration(row.contact().a(), armA);
            Vec2 accelerationB = pointAcceleration(row.contact().b(), armB);
            double acceleration = (accelerationB.x - accelerationA.x) * row.axisX() + (accelerationB.y - accelerationA.y) * row.axisY();
            if (speed * acceleration >= 0) {
                continue;
            }
            double time = -speed / acceleration;
            if (time > 0 && time < segmentDuration) {
                earliest = Math.min(earliest, time);
            }
        }
        return earliest;
    }

    /** Adds an axis-aligned contact load to both bodies with its center-of-mass torques. */
    private static void accumulateContactLoad(IdentityHashMap<PhysicalBody, LoadAccumulator> loads, ConstraintRow row, double magnitude) {
        double forceX = row.axisX() * magnitude;
        double forceY = row.axisY() * magnitude;
        LoadAccumulator loadA = loads.get(row.contact().a());
        LoadAccumulator loadB = loads.get(row.contact().b());
        loadA.x -= forceX;
        loadA.y -= forceY;
        loadA.torque -= row.armA.x * forceY - row.armA.y * forceX;
        loadB.x += forceX;
        loadB.y += forceY;
        loadB.torque += row.armB.x * forceY - row.armB.y * forceX;
    }

    private static IdentityHashMap<PhysicalBody, LoadAccumulator> emptyLoads(PhysicsRegistry registry) {
        IdentityHashMap<PhysicalBody, LoadAccumulator> loads = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            loads.put(body, new LoadAccumulator());
        }
        return loads;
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
        Vec2 firstArm = first.arm(body);
        Vec2 secondArm = second.arm(body);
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
        return Math.max(0, tangent.staticCoefficient() * (normal.lambda() + normal.supportImpulse()) - Math.abs(tangent.supportImpulse()));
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

    /** Temporary force and torque additions that must be removed after one integration segment. */
    static final class PreparedLoads implements AutoCloseable {
        private final List<PreparedLoad> loads;
        private final double nextKineticTransitionSeconds;
        private final List<StructuralLoad> structuralLoads;
        private final List<ConstraintRow> rows;
        private final IdentityHashMap<PhysicalBody, LoadAccumulator> reactions;
        private boolean closed;

        private PreparedLoads(List<PreparedLoad> loads, double nextKineticTransitionSeconds, List<StructuralLoad> structuralLoads, List<ConstraintRow> rows, IdentityHashMap<PhysicalBody, LoadAccumulator> reactions) {
            this.loads = loads;
            this.nextKineticTransitionSeconds = nextKineticTransitionSeconds;
            this.structuralLoads = structuralLoads;
            this.rows = rows;
            this.reactions = reactions;
        }

        double nextKineticTransitionSeconds() { return nextKineticTransitionSeconds; }
        List<StructuralLoad> structuralLoads() { return structuralLoads; }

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
    private record EndpointContact(Vec2 armA, Vec2 armB, double nx, double ny) { }

    /** Carries the second half of the support impulse and the corresponding average structural loads. */
    static final class EndpointCorrection {
        private final IdentityHashMap<PhysicalBody, LoadAccumulator> impulses;
        private final List<StructuralLoad> structuralLoads;

        private EndpointCorrection(IdentityHashMap<PhysicalBody, LoadAccumulator> impulses, List<StructuralLoad> structuralLoads) {
            this.impulses = impulses;
            this.structuralLoads = structuralLoads;
        }

        List<StructuralLoad> structuralLoads() { return structuralLoads; }

        void apply(PhysicsRegistry registry) { applyImpulses(registry, impulses); }
    }

    private enum ForcePass { FIRST, FINAL, ENDPOINT }

    private static final class LoadAccumulator {
        private double x;
        private double y;
        private double torque;
    }

    private static final class StructuralLoadAccumulator {
        private double forceMagnitude;
        private double torqueMagnitude;
    }

    private static final class ReactionAccumulator {
        private double normal;
        private double friction;
    }

    private record ExternalLoad(double forceX, double forceY, double torque) {
        private static final ExternalLoad ZERO = new ExternalLoad(0, 0, 0);
    }

    private static final class ConstraintRow {
        private final RigidCollisionDetector.Contact contact;
        private final Vec2 armA;
        private final Vec2 armB;
        private final double axisX;
        private final double axisY;
        private final double baseValue;
        private double lambda;
        private ConstraintRow tangentPartner;
        private ConstraintRow normalPartner;
        private double supportImpulse;
        private double staticCoefficient;
        private double kineticCoefficient;
        private double slipDirection;
        private boolean kinetic;

        private ConstraintRow(RigidCollisionDetector.Contact contact, double axisX, double axisY, double baseValue) {
            this(contact, RigidContactSolver.arm(contact, contact.a()), RigidContactSolver.arm(contact, contact.b()), axisX, axisY, baseValue);
        }

        private ConstraintRow(RigidCollisionDetector.Contact contact, Vec2 armA, Vec2 armB, double axisX, double axisY, double baseValue) {
            this.contact = contact;
            this.armA = armA;
            this.armB = armB;
            this.axisX = axisX;
            this.axisY = axisY;
            this.baseValue = baseValue;
        }

        private RigidCollisionDetector.Contact contact() { return contact; }
        private Vec2 arm(PhysicalBody body) { return body == contact.a() ? armA : armB; }
        private double axisX() { return axisX; }
        private double axisY() { return axisY; }
        private double baseValue() { return baseValue; }
        private double lambda() { return lambda; }
        private void setLambda(double lambda) { this.lambda = lambda; }
        private ConstraintRow tangentPartner() { return tangentPartner; }
        private ConstraintRow normalPartner() { return normalPartner; }
        private double staticCoefficient() { return staticCoefficient; }
        private double kineticCoefficient() { return kineticCoefficient; }
        private double slipDirection() { return slipDirection; }
        private boolean isKinetic() { return kinetic; }
        private double supportImpulse() { return supportImpulse; }
        private void setTangentPartner(ConstraintRow tangent) { tangentPartner = tangent; }
        private void setNormalPartner(ConstraintRow normal, double staticCoefficient, double kineticCoefficient, boolean kinetic, double slipDirection) {
            normalPartner = normal;
            this.staticCoefficient = staticCoefficient;
            this.kineticCoefficient = kineticCoefficient;
            this.kinetic = kinetic;
            this.slipDirection = slipDirection;
        }
        private void setKinetic(boolean kinetic, double direction) {
            this.kinetic = kinetic;
            slipDirection = direction;
        }
        private void setSupportImpulse(double supportImpulse) { this.supportImpulse = supportImpulse; }
    }
}
