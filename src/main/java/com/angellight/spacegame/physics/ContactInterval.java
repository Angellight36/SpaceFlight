package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleConsumer;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;

/**
 * Advances one potentially interacting group over a held gravity/thrust sample.
 * Positions are stored as offsets for the interval so small contact motion does not
 * repeatedly round against astronomical world coordinates.
 */
final class ContactInterval {
    private static final int STRIDE = 6;
    private static final int ANGLE = 4;
    private static final int OMEGA = 5;
    private static final int HARD_ITERATIONS = 96;
    private static final int MAX_SEGMENTS = 16384;
    private static final double SPEED_EPSILON = 1e-10;
    private static final double POSITION_ABSOLUTE_ERROR = 2e-9;
    private static final double ANGLE_ABSOLUTE_ERROR = 2e-9;
    private static final double VELOCITY_ABSOLUTE_ERROR = 1e-8;
    private static final double ANGULAR_VELOCITY_ABSOLUTE_ERROR = 2e-8;
    private static final double OTHER_ABSOLUTE_ERROR = 1e-8;
    private static final double RELATIVE_ERROR = 2e-6;
    private final CollisionSolver solver;
    private final Body[] bodies;
    private final Body[] registryOrder;
    private final List<Pair> pairs = new ArrayList<>();
    private final double[] state;
    private String lastAccuracyRejection = "none";
    private long accuracyRejections;

    /**
     * Builds reusable interval state for the registry's current bodies and eligible collider
     * pairs. Bodies are ordered by persistent ID for pair processing; a separate registry-order
     * array lets {@link #matches(PhysicsRegistry)} detect later structural changes.
     * This constructor does not advance or register any body.
     */
    ContactInterval(CollisionSolver solver, PhysicsRegistry registry) {
        this.solver = solver;
        List<PhysicalBody> ordered = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) ordered.add(body);
        ordered.sort(Comparator.comparingLong(PhysicalBody::getID));
        bodies = new Body[ordered.size()];
        registryOrder = new Body[bodies.length];
        state = new double[STRIDE * bodies.length];
        for (int i = 0; i < bodies.length; i++) {
            PhysicalBody body = ordered.get(i);
            bodies[i] = new Body(body, STRIDE * i);
            for (int j = 0; j < registryOrder.length; j++) {
                if (registry.bodies.get(j) == body) {
                    registryOrder[j] = bodies[i];
                }
            }
            if (!CollisionSolver.participates(body)) {
                continue;
            }
            for (int j = 0; j < i; j++) {
                if (CollisionSolver.participates(bodies[j].body())) {
                    pairs.add(new Pair(solver, bodies[j], bodies[i]));
                }
            }
        }
    }

    /**
     * Checks whether the cached body order and properties still match the registry. A changed
     * mass, collider, geometry, inertia, or friction requires a new interval workspace.
     */
    boolean matches(PhysicsRegistry registry) {
        if (registry.bodies.size() != registryOrder.length) {
            return false;
        }
        for (int i = 0; i < registryOrder.length; i++) {
            if (!registryOrder[i].matches(registry.bodies.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Starts a new trial from current body positions, velocities, and prepared external forces.
     * The packed state stores position and angle as offsets from the sampled pose, with velocity
     * in universe axes. Existing contact friction modes survive between intervals.
     */
    void reset() {
        for (Body body : bodies) {
            body.reset();
            int k = body.index();
            state[k] = state[k + 1] = 0;
            var velocity = body.body().getVelocity();
            state[k + 2] = velocity.x;
            state[k + 3] = velocity.y;
            state[k + ANGLE] = 0;
            state[k + OMEGA] = body.body().getAngularVelocity();
        }
        for (Pair pair : pairs) pair.tolerance = CollisionSolver.tolerance(pair.a.body(), pair.b.body());
        for (Pair pair : pairs) {
            if (pair.wasTouching) {
                continue;
            }
            Contact contact = contact(pair, state);
            pair.frictionMode = Math.abs(contact.tangentSpeed()) > SPEED_EPSILON ? Pair.SLIDING : Pair.STICKING;
        }
    }

    /**
     * Temporarily adds the current compliant-contact force and torque to the prepared body loads
     * while calling {@code observer} at {@code time} in simulation seconds. The original loads
     * are restored even if the observer throws; no poses are advanced. The {@code dt} argument
     * is supplied by the observation caller but is not used by this instantaneous sample.
     */
    void observe(double dt, double time, DoubleConsumer observer) {
        Derivative sample = forces(state, false);
        double[] stored = new double[3 * bodies.length];
        for (int i = 0; i < bodies.length; i++) {
            Body body = bodies[i];
            var force = body.body().getAccumulatedForceRef();
            stored[3 * i] = force.x;
            stored[3 * i + 1] = force.y;
            stored[3 * i + 2] = body.body().getAccumulatedTorque();
            force.x += (sample.values()[body.index() + 2] - body.ax()) / body.inverseMass();
            force.y += (sample.values()[body.index() + 3] - body.ay()) / body.inverseMass();
            body.body().addTorque((sample.values()[body.index() + OMEGA] - body.alpha) / body.inverseInertia);
        }
        try {
            observer.accept(time);
        } finally {
            for (int i = 0; i < bodies.length; i++) {
                var force = bodies[i].body().getAccumulatedForceRef();
                force.x = stored[3 * i];
                force.y = stored[3 * i + 1];
                bodies[i].body().setAccumulatedTorque(stored[3 * i + 2]);
            }
        }
    }

    /** Resolves existing hard-limit contacts and publishes the resulting velocity changes without advancing time. */
    void resolveExisting() {
        enforceHardLimits(0);
        publishMotion();
    }

    /**
     * Advances the sampled bodies through {@code duration} seconds, using the prepared external
     * loads held by {@link #reset()}. Free flight advances to the next swept contact; active
     * contacts use rigid support, an isolated analytic solution, or adaptive numerical segments.
     * Hard deformation limits and contact transitions are handled between accepted segments.
     * On success, final poses and derivatives are committed parent frame first and prepared forces
     * are cleared. If refinement cannot finish, an exception describes the uncommitted trial state.
     */
    void advance(double duration) {
        enforceHardLimits(duration);
        double remaining = duration;
        double suggestion = duration;
        double minimumAcceptedSegment = Double.POSITIVE_INFINITY;
        lastAccuracyRejection = "none";
        accuracyRejections = 0;
        int segments = 0;
        while (remaining > 0) {
            if (++segments > MAX_SEGMENTS) {
                List<Contact> remainingContacts = engaged(state);
                throw budgetFailure(duration, remaining, segments, minimumAcceptedSegment, remainingContacts);
            }
            List<Contact> active = engaged(state);
            if (active.isEmpty()) {
                double time = nextCrossing(remaining, null);
                if (!Double.isFinite(time)) {
                    time = remaining;
                }
                else {
                    solver.event();
                }
                fly(time);
                recordContactState();
                remaining = consume(remaining, time);
                enforceHardLimits(remaining);
                suggestion = remaining;
                continue;
            }
            if (settleNegligibleSlip(active, remaining)) {
                recordContactState();
                continue;
            }
            if (holdRigid(active, remaining)) {
                break;
            }
            double exact = analyticSegment(active, remaining);
            if (exact > 0) {
                minimumAcceptedSegment = Math.min(minimumAcceptedSegment, exact);
                recordContactState();
                remaining = consume(remaining, exact);
                enforceHardLimits(remaining);
                suggestion = remaining;
                continue;
            }
            double extracted = numericalSegment(remaining, suggestion, active);
            minimumAcceptedSegment = Math.min(minimumAcceptedSegment, extracted);
            recordContactState();
            remaining = consume(remaining, extracted);
            suggestion = Math.min(remaining, 2 * extracted);
            enforceHardLimits(remaining);
        }
        double[] targetHeadings = new double[bodies.length];
        double[] targetAngularVelocities = new double[bodies.length];
        for (Body motion : bodies) {
            PhysicalBody body = motion.body();
            int k = motion.index();
            targetAngularVelocities[k / STRIDE] = motion.angularContact ? state[k + OMEGA] : body.getAngularVelocity() + motion.alpha * duration;
            double angularDisplacement = motion.angularContact ? state[k + ANGLE] : targetAngularVelocities[k / STRIDE] * duration;
            targetHeadings[k / STRIDE] = body.getHeading().getTheta() + angularDisplacement;
        }
        Derivative last = forces(state, false);
        // Commit a parent's complete final pose and derivatives before converting
        // any child's inertial state into that frame. Split passes rotate children twice.
        for (Body motion : frameOrderedBodies()) {
            PhysicalBody body = motion.body();
            int k = motion.index();
            com.angellight.spacegame.math.Angle2D heading = new com.angellight.spacegame.math.Angle2D();
            heading.setAngle(targetHeadings[k / STRIDE]);
            body.setPosition(motion.x() + state[k], motion.y() + state[k + 1]);
            body.setHeading(heading);
            body.setAngularVelocity(targetAngularVelocities[k / STRIDE]);
            body.setAngularAcceleration(last.values()[k + OMEGA]);
            body.setVelocity(state[k + 2], state[k + 3]);
            body.setAcceleration(last.values()[k + 2], last.values()[k + 3]);
            body.clearForces();
        }
    }

    /**
     * Wraps a numerical failure with the stage name and a snapshot of the current trial bodies.
     * The original exception is retained as the cause; the method itself does not modify or commit
     * the trial state. Callers use it before propagating a failed collision interval to the server.
     */
    CollisionResolutionException numericalFailure(String stage, RuntimeException cause) {
        return new CollisionResolutionException("Collision interval failed during " + stage + "; the current interval's integrated body poses have not been committed.\n" + describeState(), cause);
    }

    /**
     * Captures the uncommitted interval state when collision event refinement cannot make progress.
     * The diagnostic includes both accepted and rejected segment information so the caller can
     * pause without publishing the trial state as authoritative motion.
     */
    private CollisionResolutionException budgetFailure(double duration, double remaining, int segments, double minimumAcceptedSegment, List<Contact> contacts) {
        StringBuilder message = new StringBuilder("Continuous contact interval exceeded its event/refinement budget.");
        message.append("\nRemaining seconds: ").append(remaining);
        message.append("\nPhysics interval seconds: ").append(duration);
        message.append("\nEvent/refinement segments: ").append(segments);
        message.append("\nMinimum accepted segment seconds: ").append(minimumAcceptedSegment);
        message.append("\nMean accepted progress seconds: ").append((duration - remaining) / Math.max(1, segments - 1));
        message.append("\nAdaptive accuracy rejections: ").append(accuracyRejections).append("; last rejected component: ").append(lastAccuracyRejection);
        message.append("\nActive contacts: ").append(contacts.size());
        message.append("\nSolver work: ").append(solver.work());
        for (Contact contact : contacts) {
            Pair pair = contact.pair();
            double armA = contact.rx() * contact.ny() - contact.ry() * contact.nx();
            double armB = (contact.rx() - contact.x()) * contact.ny() - (contact.ry() - contact.y()) * contact.nx();
            message.append("\nContact ").append(pair.a.body().getID()).append('/').append(pair.b.body().getID());
            message.append(" normal=").append(contact.nx()).append(',').append(contact.ny());
            message.append(" depth=").append(contact.depth()).append(" m capacity=").append(pair.capacity).append(" m");
            message.append(" compressionA/B=").append(contact.compressionA()).append('/').append(contact.compressionB()).append(" m");
            message.append(" normal/tangent speed=").append(contact.normalSpeed()).append('/').append(contact.tangentSpeed()).append(" m/s");
            message.append(" arms=").append(armA).append('/').append(armB).append(" m");
            message.append(" relative angular speed=").append(state[pair.b.index() + OMEGA] - state[pair.a.index() + OMEGA]).append(" rad/s");
            message.append(" friction mode=").append(pair.frictionMode == Pair.STICKING ? "sticking" : "sliding");
            message.append(" coefficients static/kinetic=").append(pair.staticFriction).append('/').append(pair.kineticFriction);
        }
        message.append(describeState());
        return new CollisionResolutionException(message.toString());
    }

    /** Describes the current trial state for a collision failure report. */
    private String describeState() {
        return describeState(state);
    }

    /**
     * Formats body kinematics, geometry, material and force data from the supplied integration state.
     * Position components are interval-relative offsets, so the immutable body positions are added
     * only while building the human-readable world coordinates.
     */
    private String describeState(double[] diagnosticState) {
        StringBuilder message = new StringBuilder("\nBodies at last uncommitted collision trial:");
        for (Body body : bodies) {
            PhysicalBody physical = body.body();
            int index = body.index();
            com.angellight.spacegame.math.Vec2 position = physical.getPosition();
            com.angellight.spacegame.math.Vec2 velocity = physical.getVelocity();
            com.angellight.spacegame.math.Vec2 acceleration = physical.getAcceleration();
            com.angellight.spacegame.math.Vec2 force = physical.getAccumulatedForce();
            ReferenceFrame frame = physical.getReferenceFrame();
            message.append("\nID ").append(physical.getID()).append(" mass=").append(physical.getMass()).append(" kg gravMass=").append(physical.getGravitationalMass()).append(" kg");
            message.append(" position=").append(vector(position)).append(" trialOffset=").append(diagnosticState[index]).append(',').append(diagnosticState[index + 1]).append(" m");
            message.append(" velocity=").append(vector(velocity)).append(" trialVelocity=").append(diagnosticState[index + 2]).append(',').append(diagnosticState[index + 3]).append(" m/s");
            message.append(" acceleration=").append(vector(acceleration)).append(" appliedForce(local)=").append(vector(force)).append(" N");
            message.append(" heading=").append(physical.getHeading().getTheta() + diagnosticState[index + ANGLE]).append(" rad angularVelocity=").append(diagnosticState[index + OMEGA]).append(" rad/s");
            message.append(" angularAcceleration=").append(physical.getAngularAcceleration()).append(" rad/s^2 appliedTorque=").append(physical.getAccumulatedTorque()).append(" N m");
            message.append(" inertia=").append(physical.getMomentOfInertia()).append(" kg m^2 centerOfMass=").append(physical.getCenterOfMass());
            message.append(" massGeometry=").append(describeGeometry(physical.getMassGeometry()));
            message.append(" referenceFrameOwner=").append(frame.getOwnerID()).append(" parentOwner=").append(frame.getParent() == null ? -1 : frame.getParent().getOwnerID()).append(" depth=").append(frame.getDepth()).append(" orientation=").append(frame.getUniverseOrientation()).append(" rad frameOmega=").append(frame.getUniverseAngularVelocity()).append(" rad/s");
            Collider collider = physical.getCollider();
            if (collider == null) {
                message.append(" collider=none");
            } else {
                CollisionMaterial material = collider.getMaterial();
                message.append(" colliderGeometry=").append(describeGeometry(collider.getGeometry()));
                message.append(" colliderRadius=").append(collider.getRadius()).append(" true geometry");
                message.append(" effectiveCuts=").append(collider.getContactPlanes());
                message.append(" material=[stiffness=").append(material.stiffness()).append(" N/m,damping=").append(material.damping()).append(" N s/m,maxCompression=").append(material.maxCompression()).append(" m,breakable=").append(material.breakable()).append(",restitution=").append(material.restitution()).append("]");
                message.append(" friction=[static=").append(collider.getStaticFriction()).append(",kinetic=").append(collider.getKineticFriction()).append("] failed=").append(collider.isFailed());
                message.append(" materialFailurePending=").append(solver.failurePending(physical));
            }
        }
        message.append("\nContacts:");
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            Contact contact = contact(pair, diagnosticState);
            if (contact.depth() < -pair.tolerance) {
                continue;
            }
            double armA = contact.rx() * contact.ny() - contact.ry() * contact.nx();
            double armB = (contact.rx() - contact.x()) * contact.ny() - (contact.ry() - contact.y()) * contact.nx();
            message.append("\nPair ").append(pair.a.body().getID()).append('/').append(pair.b.body().getID());
            message.append(" normal=").append(contact.nx()).append(',').append(contact.ny());
            message.append(" depth/capacity=").append(contact.depth()).append('/').append(pair.capacity).append(" m");
            message.append(" normalSpeed/tangentSpeed=").append(contact.normalSpeed()).append('/').append(contact.tangentSpeed()).append(" m/s");
            message.append(" arms=").append(armA).append('/').append(armB).append(" m");
            message.append(" compressionA/B=").append(contact.compressionA()).append('/').append(contact.compressionB()).append(" m");
            message.append(" relativeOmega=").append(diagnosticState[pair.b.index() + OMEGA] - diagnosticState[pair.a.index() + OMEGA]).append(" rad/s");
            message.append(" frictionMode=").append(pair.frictionMode == Pair.STICKING ? "sticking" : "sliding");
        }
        return message.toString();
    }

    /** Formats a double-precision vector without converting it through a renderer float. */
    private static String vector(com.angellight.spacegame.math.Vec2 vector) {
        return "(" + vector.x + "," + vector.y + ")";
    }

    /** Reports the concrete collider shape and its dimensions for numerical diagnostics. */
    private static String describeGeometry(Geometry geometry) {
        if (geometry == null) {
            return "none";
        }
        if (geometry instanceof Circle circle) {
            return "Circle(radius=" + circle.radius() + " m)";
        }
        if (geometry instanceof OrientedBox box) {
            return "OrientedBox(halfWidth=" + box.halfWidth() + " m,halfHeight=" + box.halfHeight() + " m,offset=" + box.x() + "," + box.y() + " m,angle=" + box.angle() + " rad)";
        }
        if (geometry instanceof ConvexPolygon polygon) {
            return "ConvexPolygon(vertices=" + polygon.vertices() + ")";
        }
        return geometry.getClass().getName() + "(boundingRadius=" + geometry.boundingRadius() + " m)";
    }

    /**
     * Removes only sub-tolerance tangential drift from contacts whose static-friction solution
     * already supports rest. The paired changes are computed together before they are applied.
     */
    private boolean settleNegligibleSlip(List<Contact> active, double remaining) {
        Derivative loads = forces(state, false);
        double[] velocityChanges = new double[state.length];
        List<CapturedSlip> captured = new ArrayList<>();
        for (Contact contact : active) {
            Pair pair = contact.pair();
            double slip = contact.tangentSpeed();
            if (pair.capacity == 0) {
                continue;
            }
            ContactForce load = measured(loads, pair);
            if (load == null || load.normal() <= 0) {
                continue;
            }
            double staticLimit = pair.staticFriction * load.normal();
            if (pair.frictionMode == Pair.SLIDING && Math.abs(slip) <= SPEED_EPSILON && Math.abs(load.tangentDemand()) <= staticLimit) {
                pair.frictionMode = Pair.STICKING;
            }
            if (pair.frictionMode == Pair.STICKING && Math.abs(load.tangentDemand()) > staticLimit) {
                pair.frictionMode = Pair.SLIDING;
            }
            if (Math.abs(slip) <= SPEED_EPSILON || pair.kineticFriction == 0) {
                continue;
            }
            double response = response(contact, true);
            double deceleration = pair.kineticFriction * load.normal() * response;
            if (!(deceleration > 0) || !Double.isFinite(deceleration)) {
                continue;
            }
            double stopTime = Math.abs(slip) / deceleration;
            double stopDistance = slip * slip / (2 * deceleration);
            if (pair.frictionMode == Pair.STICKING && stopDistance > pair.tolerance) {
                pair.frictionMode = Pair.SLIDING;
            }
            if (pair.frictionMode == Pair.SLIDING && Math.abs(load.tangentDemand()) > staticLimit) {
                continue;
            }
            if (stopDistance > pair.tolerance || stopTime > remaining * 1e-4) {
                continue;
            }
            double impulse = -slip / response;
            linearChange(velocityChanges, contact, 0, impulse, 2);
            captured.add(new CapturedSlip(contact, impulse, 0.5 * slip * slip / response));
        }
        if (captured.isEmpty()) {
            return false;
        }
        for (int i = 0; i < state.length; i++) state[i] += velocityChanges[i];
        for (CapturedSlip slip : captured) {
            Contact contact = slip.contact();
            contact.pair().frictionMode = Pair.STICKING;
            solver.frictionDissipation(contact.pair().geometry(contact), slip.energyLoss());
        }
        solver.analytical();
        return true;
    }

    /**
     * Advances a single rigid resting contact with its exact support acceleration when the
     * contact normal remains fixed for the requested duration.
     */
    private boolean holdRigid(List<Contact> active, double duration) {
        if (active.size() != 1) {
            return false;
        }
        Contact c = active.get(0);
        Pair pair = c.pair();
        if (!pair.circular && !fixedNormal(c, duration)) {
            return false;
        }
        if (c.depth() < pair.capacity - pair.tolerance || Math.abs(c.normalSpeed()) > SPEED_EPSILON || Math.abs(c.tangentSpeed()) > SPEED_EPSILON) {
            return false;
        }
        if (pair.ma.breakable() || pair.mb.breakable()) {
            return false;
        }
        double ax = pair.b.ax() - pair.a.ax();
        double ay = pair.b.ay() - pair.a.ay();
        double normal = -(ax * c.nx() + ay * c.ny()) / pair.inverse;
        double tangent = -(-ax * c.ny() + ay * c.nx()) / pair.inverse;
        if (pair.rotational) {
            if (Math.abs(tangent) > SPEED_EPSILON || Math.abs(pair.a.alpha) + Math.abs(pair.b.alpha) > SPEED_EPSILON) {
                return false;
            }
            if (curvature(c, state) > SPEED_EPSILON) {
                return false;
            }
        }
        if (normal < pair.spring(c.depth()) || Math.abs(tangent) > pair.staticFriction * normal || !isolated(pair, duration)) {
            return false;
        }
        fly(duration);
        double halfTimeSquared = 0.5 * duration * duration;
        linearChange(state, c, normal * halfTimeSquared - c.normalSpeed() * duration / pair.inverse, tangent * halfTimeSquared - c.tangentSpeed() * duration / pair.inverse, 0);
        linearChange(state, c, normal * duration - c.normalSpeed() / pair.inverse, tangent * duration - c.tangentSpeed() / pair.inverse, 2);
        if (solver.observing()) {
            solver.force(pair.geometry(c), c.nx() * normal - c.ny() * tangent, c.ny() * normal + c.nx() * tangent, 0, 0);
        }
        solver.analytical();
        return true;
    }

    /** Subtracts an accepted interval and rejects floating-point updates that make no progress. */
    private static double consume(double remaining, double elapsed) {
        double left = remaining - elapsed;
        if (left >= remaining) {
            throw new IllegalStateException("Contact interval could not advance");
        }
        return left <= 8 * Math.ulp(remaining) ? 0 : left;
    }

    /** Commits this interval's relative kinematics to the owned physical bodies. */
    private void publishMotion() {
        for (Body body : frameOrderedBodies()) {
            int k = body.index();
            if (body.angularContact) {
                body.body().setAngularVelocity(state[k + OMEGA]);
            }
            body.body().setPosition(body.x() + state[k], body.y() + state[k + 1]);
            body.body().setVelocity(state[k + 2], state[k + 3]);
        }
    }

    /** Orders body writes by frame depth so parents are committed before their children. */
    private List<Body> frameOrderedBodies() {
        List<Body> order = new ArrayList<>();
        for (Body body : bodies) order.add(body);
        for (int i = 1; i < order.size(); i++) {
            Body value = order.get(i);
            int depth = value.body().getCoordinateFrame().getDepth();
            int j = i - 1;
            while (j >= 0 && order.get(j).body().getCoordinateFrame().getDepth() > depth) {
                order.set(j + 1, order.get(j));
                j--;
            }
            order.set(j + 1, value);
        }
        return order;
    }

    /** Advances unconstrained bodies using the force sample held for this collision interval. */
    private void fly(double time) {
        for (Body body : bodies) {
            int k = body.index();
            state[k] += (state[k + 2] + 0.5 * body.ax() * time) * time;
            state[k + 1] += (state[k + 3] + 0.5 * body.ay() * time) * time;
            state[k + 2] += body.ax() * time;
            state[k + 3] += body.ay() * time;
            state[k + ANGLE] += (state[k + OMEGA] + 0.5 * body.alpha * time) * time;
            state[k + OMEGA] += body.alpha * time;
        }
    }

    /** Finds active compliant contacts at a candidate state, excluding disabled or failed pairs. */
    private List<Contact> engaged(double[] at) {
        List<Contact> active = new ArrayList<>();
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            Contact c = contact(pair, at);
            if (c.depth() < -pair.tolerance) {
                continue;
            }
            double externalNormal = (pair.b.ax() - pair.a.ax()) * c.nx() + (pair.b.ay() - pair.a.ay()) * c.ny();
            if (!pair.circular || c.depth() > pair.tolerance || c.normalSpeed() < -SPEED_EPSILON || (Math.abs(c.normalSpeed()) <= SPEED_EPSILON && externalNormal < 0)) {
                active.add(c);
            }
        }
        return active;
    }

    /**
     * Builds contact geometry and relative point motion for one body pair.
     * The state positions are offsets from interval-start world positions.
     */
    private static Contact contact(Pair pair, double[] at) {
        int a = pair.a.index();
        int b = pair.b.index();
        double x = (pair.b.x() - pair.a.x()) + (at[b] - at[a]);
        double y = (pair.b.y() - pair.a.y()) + (at[b + 1] - at[a + 1]);
        double distance = Math.hypot(x, y);
        double nx;
        double ny;
        double depth;
        double planeA;
        double planeB;
        double tangentX;
        double tangentY;
        boolean outside = distance - pair.radius > pair.tolerance;
        if (pair.circular || outside) {
            nx = distance == 0 ? 1 : x / distance;
            ny = distance == 0 ? 0 : y / distance;
            depth = pair.radius - distance;
            planeA = pair.a.radius;
            planeB = distance - pair.b.radius;
            tangentX = tangentY = 0;
        } else {
            var hit = convex(pair, x, y, at[a + ANGLE], at[b + ANGLE]);
            nx = hit.nx();
            ny = hit.ny();
            depth = hit.depth();
            planeA = hit.planeA();
            planeB = hit.planeB();
            tangentX = hit.tangentX();
            tangentY = hit.tangentY();
        }
        double compressionA = CollisionSolver.compressionA(pair.ma, pair.mb, depth);
        double total = Math.max(0, Math.min(depth, pair.capacity));
        double normalPosition = 0.5 * (planeA + planeB + total - 2 * compressionA);
        double rx = tangentX + nx * normalPosition;
        double ry = tangentY + ny * normalPosition;
        double vx = at[b + 2] - at[a + 2];
        double vy = at[b + 3] - at[a + 3];
        if (pair.rotational) {
            vx += at[a + OMEGA] * ry - at[b + OMEGA] * (ry - y);
            vy += at[b + OMEGA] * (rx - x) - at[a + OMEGA] * rx;
        }
        return new Contact(pair, x, y, nx, ny, distance, depth, vx * nx + vy * ny, -vx * ny + vy * nx, rx, ry, planeA, planeB, compressionA, total - compressionA);
    }

    /** Evaluates oriented convex geometry at relative translation and angular offsets. */
    private static ConvexContact.Hit convex(Pair pair, double x, double y, double angleA, double angleB) {
        double a = pair.a.heading + angleA;
        double b = pair.b.heading + angleB;
        double ax = Math.cos(a) * pair.a.centerX - Math.sin(a) * pair.a.centerY;
        double ay = Math.sin(a) * pair.a.centerX + Math.cos(a) * pair.a.centerY;
        double bx = Math.cos(b) * pair.b.centerX - Math.sin(b) * pair.b.centerY;
        double by = Math.sin(b) * pair.b.centerX + Math.cos(b) * pair.b.centerY;
        return ConvexContact.find(pair.a.geometry, a, -ax, -ay, pair.b.geometry, b, x - bx, y - by);
    }

    /** Samples current world-space contact geometry for diagnostic capture without advancing the pair. */
    static CollisionDiagnostics.Geometry currentGeometry(PhysicalBody a, PhysicalBody b) {
        Body first = new Body(a, 0);
        Body second = new Body(b, STRIDE);
        first.reset();
        second.reset();
        Pair pair = new Pair(null, first, second);
        Contact contact = contact(pair, new double[2 * STRIDE]);
        return contact.depth() >= -pair.tolerance ? pair.geometry(contact) : null;
    }

    /** Returns the earliest predicted contact-boundary crossing among enabled pairs. */
    private double nextCrossing(double horizon, double[] derivative) {
        double first = Double.POSITIVE_INFINITY;
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            solver.checked();
            int a = pair.a.index();
            int b = pair.b.index();
            double x = (pair.b.x() - pair.a.x()) + (state[b] - state[a]);
            double y = (pair.b.y() - pair.a.y()) + (state[b + 1] - state[a + 1]);
            double vx = state[b + 2] - state[a + 2];
            double vy = state[b + 3] - state[a + 3];
            double ax = derivative == null ? pair.b.ax() - pair.a.ax() : derivative[b + 2] - derivative[a + 2];
            double ay = derivative == null ? pair.b.ay() - pair.a.ay() : derivative[b + 3] - derivative[a + 3];
            double limit = Math.min(first, horizon);
            if (Math.abs(x) > pair.radius + (Math.abs(vx) + 0.5 * Math.abs(ax) * limit) * limit) {
                continue;
            }
            if (Math.abs(y) > pair.radius + (Math.abs(vy) + 0.5 * Math.abs(ay) * limit) * limit) {
                continue;
            }
            if (!pair.circular) {
                int oa = a + OMEGA;
                int ob = b + OMEGA;
                double alphaA = derivative == null ? pair.a.alpha : derivative[oa];
                double alphaB = derivative == null ? pair.b.alpha : derivative[ob];
                first = Math.min(first, convexCrossing(pair, x, y, vx, vy, ax, ay, state[a + ANGLE], state[b + ANGLE], state[oa], state[ob], alphaA, alphaB, limit));
                continue;
            }
            double distance = Math.hypot(x, y);
            boolean returning = distance >= pair.radius - pair.tolerance && (x * vx + y * vy) > 0;
            if (distance > pair.radius + pair.tolerance || returning) {
                first = Math.min(first, CircleSweep.crossing(x, y, vx, vy, ax, ay, pair.radius, limit, true, pair.tolerance));
            } else if (derivative != null && pair.capacity > 0) {
                double hard = pair.radius - pair.capacity;
                if (distance > hard + pair.tolerance) {
                    first = Math.min(first, CircleSweep.crossing(x, y, vx, vy, ax, ay, hard, limit, true, pair.tolerance));
                }
                if (distance < pair.radius - pair.tolerance) {
                    first = Math.min(first, CircleSweep.crossing(x, y, vx, vy, ax, ay, pair.radius, limit, false, pair.tolerance));
                }
            }
        }
        return first;
    }

    /**
     * Localizes a swept crossing for oriented polygonal shapes, including angular motion bounds.
     * A conservative broad-phase bound avoids expensive narrow-phase queries for separated pairs;
     * the advancement bound accounts for motion of every shape point.
     */
    private double convexCrossing(Pair pair, double x, double y, double vx, double vy, double ax, double ay, double angleA, double angleB, double omegaA, double omegaB, double alphaA, double alphaB, double horizon) {
        double centerTravel = (Math.hypot(vx, vy) + 0.5 * Math.hypot(ax, ay) * horizon) * horizon;
        if (Math.hypot(x, y) - pair.radius > centerTravel + pair.tolerance) {
            return Double.POSITIVE_INFINITY;
        }
        double depth = convex(pair, x, y, angleA, angleB).depth();
        // Close the tiny interval between search and contact detection, so a trial does not
        // repeatedly end just short of the true event due to rounding in world coordinates.
        double margin = Math.max(pair.tolerance * 0.5, 1e-11);
        double time = 0;
        if (depth < -pair.tolerance) {
            time = advanceToDepth(pair, x, y, vx, vy, ax, ay, angleA, angleB, omegaA, omegaB, alphaA, alphaB, horizon, depth, -margin, 1);
        } else if (depth > pair.tolerance && depth < pair.capacity - pair.tolerance) {
            double limit = advanceToDepth(pair, x, y, vx, vy, ax, ay, angleA, angleB, omegaA, omegaB, alphaA, alphaB, horizon, depth, pair.capacity - margin, 1);
            double exit = advanceToDepth(pair, x, y, vx, vy, ax, ay, angleA, angleB, omegaA, omegaB, alphaA, alphaB, horizon, depth, margin, -1);
            time = Math.min(limit, exit);
        }
        return time > 0 ? time : Double.POSITIVE_INFINITY;
    }

    /**
     * Finds the first time signed separation reaches a requested compliant or rigid depth.
     * The rotating-frame bound prevents common orbital translation from appearing as contact closure.
     */
    private double advanceToDepth(Pair pair, double x, double y, double vx, double vy, double ax, double ay, double angleA, double angleB, double omegaA, double omegaB, double alphaA, double alphaB, double horizon, double depth, double target, double sign) {
        double time = 0;
        // Signed separation is invariant under a common rotation. Bound point motion
        // in a frame rotating at the initial line-of-centers rate. A resting ship's
        // surface translation then cancels rather than masquerading as closing speed.
        // The frame rate is held constant for this search, not imposed on any body.
        double distance = Math.hypot(x, y);
        double frameOmega = distance == 0 ? 0 : ((x / distance) * vy - (y / distance) * vx) / distance;
        double speed = Math.hypot(vx + frameOmega * y, vy - frameOmega * x);
        speed += Math.hypot(ax + frameOmega * vy, ay - frameOmega * vx) * horizon;
        speed += 0.5 * Math.abs(frameOmega) * Math.hypot(ax, ay) * horizon * horizon;
        speed += pair.a.sweepRadius * (Math.abs(omegaA - frameOmega) + Math.abs(alphaA) * horizon);
        speed += pair.b.sweepRadius * (Math.abs(omegaB - frameOmega) + Math.abs(alphaB) * horizon);
        if (!(speed > 0)) {
            return Double.POSITIVE_INFINITY;
        }
        for (int scan = 0; scan < 256; scan++) {
            double gap = sign * (target - depth);
            if (gap <= 0) {
                return time;
            }
            double step = gap / speed;
            if (step > horizon - time) {
                return Double.POSITIVE_INFINITY;
            }
            time += Math.max(step, Math.max(horizon * 1e-12, 16 * Math.ulp(time)));
            if (time > horizon) {
                return Double.POSITIVE_INFINITY;
            }
            solver.checked();
            depth = convex(pair, x + (vx + 0.5 * ax * time) * time, y + (vy + 0.5 * ay * time) * time, angleA + (omegaA + 0.5 * alphaA * time) * time, angleB + (omegaB + 0.5 * alphaB * time) * time).depth();
        }
        // A nearly tangent sweep can consume many conservative increments.
        // Let the outer solver advance to the safe point and continue its search.
        solver.sweepLimit();
        return time;
    }

    /**
     * Resolves an isolated, fixed-normal compliant contact analytically when its assumptions hold.
     * Returns zero when the segment must use the general numerical integrator.
     */
    private double analyticSegment(List<Contact> active, double remaining) {
        if (active.size() != 1) {
            return 0;
        }
        Contact contact = active.get(0);
        Pair pair = contact.pair();
        if (!pair.circular && !fixedNormal(contact, remaining)) {
            return 0;
        }
        double ax = pair.b.ax() - pair.a.ax();
        double ay = pair.b.ay() - pair.a.ay();
        double closing = -contact.normalSpeed();
        double free = -(ax * contact.nx() + ay * contact.ny());
        if (pair.capacity == 0 || contact.depth() >= pair.capacity && closing >= 0) {
            return 0;
        }
        double tangentAcceleration = -ax * contact.ny() + ay * contact.nx();
        int ia = pair.a.index();
        int ib = pair.b.index();
        if (pair.rotational && Math.abs(pair.a.alpha - pair.b.alpha) > 1e-9) {
            return 0;
        }
        double tangentialTravel = (Math.abs(contact.tangentSpeed()) + 0.5 * Math.abs(tangentAcceleration) * remaining) * remaining;
        if (Math.abs(contact.tangentSpeed()) > 1e-9 || Math.abs(tangentAcceleration) > 1e-9 || tangentialTravel > pair.tolerance) {
            return 0;
        }
        if (!isolated(pair, remaining)) {
            return 0;
        }

        double depth = Math.max(0, contact.depth());
        if (Math.abs(depth - pair.kink) <= 2e-14 * pair.radius) {
            depth = pair.kink;
        }
        Branch material = pair.branch(depth, closing);
        double raw = material.force(depth, closing);
        double forceSlope = material.k() * closing + material.damping() * free;
        boolean compressed = raw > 1e-12 || (raw >= -1e-12 && forceSlope >= 0);
        Branch branch = compressed ? material : new Branch(0, 0, 0);
        double effectiveInverse = response(contact, false);
        RadialContactMotion motion = new RadialContactMotion(depth, closing, free, effectiveInverse, branch.k(), branch.preload(), branch.damping());
        double time = motion.firstTurn(1, 0, remaining);
        if (material.damping() > 0) {
            time = motion.firstTurn(material.k(), material.damping(), time);
        }
        time = eventTime(motion, time, 1, 0, 0, depth, pair.tolerance);
        time = eventTime(motion, time, 1, 0, pair.capacity, depth, pair.tolerance);
        if (pair.kink > 0 && pair.kink < pair.capacity) {
            time = eventTime(motion, time, 1, 0, pair.kink, depth, 1e-13 * pair.radius);
        }
        if (material.damping() > 0) {
            time = eventTime(motion, time, material.k(), material.damping(), -material.preload(), raw - material.preload(), 1e-12);
        }
        if (time <= 16 * Math.ulp(remaining)) {
            return 0;
        }
        RadialContactMotion.State result = motion.at(time);
        if (!Double.isFinite(result.compression()) || !Double.isFinite(result.speed())) {
            return 0;
        }
        if (!pair.circular) {
            double displacement = depth - result.compression();
            var hit = convex(pair, contact.x() + displacement * contact.nx(), contact.y() + displacement * contact.ny(), state[ia + ANGLE], state[ib + ANGLE]);
            if (Math.abs(hit.depth() - result.compression()) > 2 * pair.tolerance) {
                return 0;
            }
            if (1 - (hit.nx() * contact.nx() + hit.ny() * contact.ny()) > 1e-10) {
                return 0;
            }
        }

        fly(time);
        Contact flight = contact(pair, state);
        double dx;
        if (pair.circular) {
            double projected = flight.x() * contact.nx() + flight.y() * contact.ny();
            double required = pair.radius - result.compression();
            dx = (required - projected) / effectiveInverse;
        } else {
            // Relative flight advanced along the same unchanged normal.
            double dxFlight = flight.x() - contact.x();
            double dyFlight = flight.y() - contact.y();
            dx = (depth - result.compression() - dxFlight * contact.nx() - dyFlight * contact.ny()) / effectiveInverse;
        }
        generalizedPositionChange(state, contact, dx, 0);
        int a = pair.a.index();
        int b = pair.b.index();
        double speed = (state[b + 2] - state[a + 2]) * contact.nx() + (state[b + 3] - state[a + 3]) * contact.ny();
        double impulse = (-result.speed() - speed) / effectiveInverse;
        linearChange(state, contact, impulse, 0, 2);
        if (solver.observing()) {
            double before = 0.5 * closing * closing / effectiveInverse + CollisionSolver.elastic(pair.ma, pair.mb, depth);
            double after = 0.5 * result.speed() * result.speed() / effectiveInverse + CollisionSolver.elastic(pair.ma, pair.mb, result.compression());
            double work = free * (result.compression() - depth) / effectiveInverse;
            double loss = material.damping() == 0 ? 0 : Math.max(0, before + work - after);
            solver.force(pair.geometry(contact), contact.nx() * impulse / time, contact.ny() * impulse / time, loss, 0);
        }
        if (time < remaining) {
            solver.event();
        }
        solver.analytical();
        return time;
    }

    /** Checks whether relative rotation can turn the contact normal beyond this solver's tolerance. */
    private boolean fixedNormal(Contact contact, double horizon) {
        Pair pair = contact.pair();
        double relativeOmega = state[pair.b.index() + OMEGA] - state[pair.a.index() + OMEGA];
        double relativeAlpha = pair.b.alpha - pair.a.alpha;
        double turn = (Math.abs(relativeOmega) + Math.abs(relativeAlpha) * horizon) * horizon;
        if (turn * (pair.a.sweepRadius + pair.b.sweepRadius) > 1e-11) {
            return false;
        }
        return true;
    }

    /** Finds the first radial boundary event on a constant-acceleration motion segment. */
    private static double eventTime(RadialContactMotion motion, double horizon, double p, double v, double target, double start, double tolerance) {
        double initial = start - target;
        if (Math.abs(initial) <= tolerance) {
            return horizon;
        }
        RadialContactMotion.State edge = motion.at(horizon);
        double end = p * edge.compression() + v * edge.speed() - target;
        if ((initial > 0 && end > 0) || (initial < 0 && end < 0)) {
            return horizon;
        }
        double low = 0;
        double high = horizon;
        for (int i = 0; i < 50; i++) {
            double mid = (low + high) * 0.5;
            RadialContactMotion.State value = motion.at(mid);
            double error = p * value.compression() + v * value.speed() - target;
            if ((initial > 0) == (error > 0)) {
                low = mid;
            }
            else {
                high = mid;
            }
        }
        return high;
    }

    /**
     * Ensures replacing the active pair's motion cannot invalidate another pair's swept path
     * during the proposed analytic segment.
     */
    private boolean isolated(Pair active, double horizon) {
        // Replacing either active member's free trajectory can change a later collision.
        // A conservative envelope uses the pair's center drift plus its entire cut budget.
        for (Pair other : pairs) {
            if (other == active || !other.enabled()) {
                continue;
            }
            solver.checked();
            Body a = other.a;
            Body b = other.b;
            double extraA = member(active, a) ? active.capacity * a.inverseMass() / active.inverse : 0;
            double extraB = member(active, b) ? active.capacity * b.inverseMass() / active.inverse : 0;
            double range = other.radius + other.tolerance + extraA + extraB;
            double dx = (b.x() - a.x()) + (state[b.index()] - state[a.index()]);
            double dy = (b.y() - a.y()) + (state[b.index() + 1] - state[a.index() + 1]);
            double vx = isolatedVelocity(active, b, 0) - isolatedVelocity(active, a, 0);
            double vy = isolatedVelocity(active, b, 1) - isolatedVelocity(active, a, 1);
            double ax = isolatedAcceleration(active, b, 0) - isolatedAcceleration(active, a, 0);
            double ay = isolatedAcceleration(active, b, 1) - isolatedAcceleration(active, a, 1);
            double width = (Math.abs(vx) + 0.5 * Math.abs(ax) * horizon) * horizon;
            double height = (Math.abs(vy) + 0.5 * Math.abs(ay) * horizon) * horizon;
            if (Math.abs(dx) <= range + width && Math.abs(dy) <= range + height) {
                return false;
            }
        }
        return true;
    }

    /** Tests pair membership by workspace-body identity. */
    private static boolean member(Pair pair, Body body) { return pair.a == body || pair.b == body; }

    /** Returns a body's velocity when the active pair's normal impulse is applied in isolation. */
    private double isolatedVelocity(Pair pair, Body body, int axis) {
        if (!member(pair, body)) {
            return state[body.index() + 2 + axis];
        }
        return (state[pair.a.index() + 2 + axis] * pair.b.inverseMass() + state[pair.b.index() + 2 + axis] * pair.a.inverseMass()) / pair.inverse;
    }

    /** Returns the corresponding isolated acceleration while retaining each body's prepared force. */
    private static double isolatedAcceleration(Pair pair, Body body, int axis) {
        if (!member(pair, body)) {
            return axis == 0 ? body.ax() : body.ay();
        }
        double a = axis == 0 ? pair.a.ax() : pair.a.ay();
        double b = axis == 0 ? pair.b.ax() : pair.b.ay();
        return (a * pair.b.inverseMass() + b * pair.a.inverseMass()) / pair.inverse;
    }

    /**
     * Attempts one adaptive RK4 segment, shortening it at predicted contact, friction, or material
     * boundaries. State is committed only after the error and hard-limit checks accept the trial.
     */
    private double numericalSegment(double remaining, double suggestion, List<Contact> active) {
        double time = Math.min(remaining, suggestion);
        for (Contact c : active) {
            Pair pair = c.pair();
            double inverse = response(c, false);
            Branch branch = pair.branch(c.depth(), -c.normalSpeed(), inverse);
            double frequency = Math.sqrt(branch.k()) * Math.sqrt(inverse);
            if (frequency > 0) {
                time = Math.min(time, 0.45 / frequency);
            }
            double decay = branch.damping() * inverse;
            if (decay > 0) {
                time = Math.min(time, 0.5 / decay);
            }
        }
        for (Body body : bodies) {
            if (!body.angularContact || body.sweepRadius == 0) {
                continue;
            }
            double rotation = Math.abs(state[body.index() + OMEGA]) + Math.abs(body.alpha) * time;
            if (rotation > 0) {
                time = Math.min(time, 0.15 / rotation);
            }
        }
        Derivative first = forces(state, true);
        double crossing = nextCrossing(time, first.values());
        if (crossing < time && crossing > 16 * Math.ulp(remaining)) {
            time = crossing;
            solver.event();
        }

        while (true) {
            if (time <= 16 * Math.ulp(remaining)) {
                throw new IllegalStateException("Continuous contact refinement reached the resolution of the timestep");
            }
            Derivative start = forces(state, true);
            double[] full = rk4(state, time, start);
            double[] middle = rk4(state, time * 0.5, start);
            Derivative secondHalf = forces(middle, true);
            double[] end = rk4(middle, time * 0.5, secondHalf);
            if (accurate(full, end, time) && respectsHardLimits(end)) {
                double event = crossingWithinTrial(time, middle, end);
                if (event > 16 * Math.ulp(remaining) && event < time * 0.999999) {
                    time = event;
                    solver.event();
                    continue;
                }
                if (solver.observing()) {
                    recordNumerical(time, start, forces(middle, true), forces(end, true));
                }
                System.arraycopy(end, 0, state, 0, end.length);
                solver.numerical();
                return time;
            }
            time *= 0.5;
            solver.rejected();
        }
    }

    /** Finds the earliest contact boundary crossed by the midpoint/end states of an RK trial. */
    private double crossingWithinTrial(double time, double[] middle, double[] end) {
        double first = Double.POSITIVE_INFINITY;
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            solver.checked();
            Contact c = contact(pair, state);
            int a = pair.a.index();
            int b = pair.b.index();
            double dx = (end[b] - state[b]) - (end[a] - state[a]);
            double dy = (end[b + 1] - state[b + 1]) - (end[a + 1] - state[a + 1]);
            double hx = (middle[b] - state[b]) - (middle[a] - state[a]);
            double hy = (middle[b + 1] - state[b + 1]) - (middle[a + 1] - state[a + 1]);
            double qx = 2 * dx - 4 * hx;
            double qy = 2 * dy - 4 * hy;
            double vx = (dx - qx) / time;
            double vy = (dy - qy) / time;
            double ax = (2 * qx / time) / time;
            double ay = (2 * qy / time) / time;
            Contact midContact = contact(pair, middle);
            Contact endContact = contact(pair, end);
            // Fit the attempted path at its start, midpoint and end. The error-controlled
            // integrator shrinks this fit when forces rotate or change significantly.
            if (!pair.circular) {
                double[] aa = angularFit(state, middle, end, a + ANGLE, time);
                double[] ab = angularFit(state, middle, end, b + ANGLE, time);
                first = Math.min(first, convexCrossing(pair, c.x(), c.y(), vx, vy, ax, ay, state[a + ANGLE], state[b + ANGLE], aa[0], ab[0], aa[1], ab[1], time));
            } else if (c.depth() < -pair.tolerance) {
                first = Math.min(first, CircleSweep.crossing(c.x(), c.y(), vx, vy, ax, ay, pair.radius, time, true, pair.tolerance));
            } else if (pair.capacity > 0 && c.depth() < pair.capacity - pair.tolerance) {
                first = Math.min(first, CircleSweep.crossing(c.x(), c.y(), vx, vy, ax, ay, pair.radius - pair.capacity, time, true, pair.tolerance));
                if (c.depth() > pair.tolerance) {
                    first = Math.min(first, CircleSweep.crossing(c.x(), c.y(), vx, vy, ax, ay, pair.radius, time, false, pair.tolerance));
                }
            }
            // A sticking contact's tiny trial slip is numerical noise, not a kinetic-friction event.
            if (pair.capacity > 0 && pair.frictionMode == Pair.SLIDING && pair.staticFriction > 0 && pair.kineticFriction > 0 && c.depth() >= -pair.tolerance) {
                first = Math.min(first, frictionZeroCrossing(c.tangentSpeed(), midContact.tangentSpeed(), endContact.tangentSpeed(), time, SPEED_EPSILON));
            }
        }
        return first;
    }

    /** Estimates when a fitted tangential speed changes sign to split static/kinetic transitions. */
    private static double frictionZeroCrossing(double start, double middle, double end, double duration, double speedTolerance) {
        if (start > speedTolerance && middle < -speedTolerance) {
            return duration * 0.5 * start / (start - middle);
        }
        if (start < -speedTolerance && middle > speedTolerance) {
            return duration * 0.5 * -start / (middle - start);
        }
        if (middle > speedTolerance && end < -speedTolerance) {
            return duration * (0.5 + 0.5 * middle / (middle - end));
        }
        if (middle < -speedTolerance && end > speedTolerance) {
            return duration * (0.5 + 0.5 * -middle / (end - middle));
        }
        return Double.POSITIVE_INFINITY;
    }

    /** Fits angular velocity and acceleration to a trial's start, midpoint and endpoint angles. */
    private static double[] angularFit(double[] origin, double[] middle, double[] end, int index, double time) {
        double delta = end[index] - origin[index];
        double quadratic = 2 * delta - 4 * (middle[index] - origin[index]);
        return new double[] {(delta - quadratic) / time, (2 * quadratic / time) / time};
    }

    /** Rejects a trial that crosses a rigid deformation boundary before event localization. */
    private boolean respectsHardLimits(double[] end) {
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            double starting = contact(pair, state).depth();
            double depth = contact(pair, end).depth();
            double allowable = Math.max(pair.capacity, starting) + Math.max(4 * pair.tolerance, 1e-8 * pair.radius);
            if (depth > allowable) {
                return false;
            }
        }
        return true;
    }

    /** Compares a full RK4 step with two half steps using component-specific position/velocity tolerances. */
    private boolean accurate(double[] full, double[] end, double time) {
        double worstRatio = 1;
        String worst = null;
        for (int i = 0; i < full.length; i++) {
            double error = Math.abs(full[i] - end[i]);
            double scale = Math.abs(end[i] - state[i]);
            int component = i % STRIDE;
            // Polygon support and friction modes have bounded branch transitions; angular speed needs a small absolute floor to avoid refinement below contact resolution.
            double absoluteLimit = absoluteAccuracyLimit(component, time);
            double limit = absoluteLimit + RELATIVE_ERROR * scale;
            double ratio = error / limit;
            if (!Double.isFinite(error) || error > limit) {
                if (ratio > worstRatio) {
                    Body body = bodies[i / STRIDE];
                    worstRatio = ratio;
                    worst = "body=" + body.body().getID() + " component=" + accuracyComponent(component) + " error=" + error + " limit=" + limit + " scale=" + scale;
                }
            }
        }
        if (worst == null) {
            return true;
        }
        accuracyRejections++;
        lastAccuracyRejection = worst;
        return false;
    }

    /** Names a packed state component for refinement diagnostics. */
    private static String accuracyComponent(int component) {
        if (component == 0) {
            return "position-x";
        }
        if (component == 1) {
            return "position-y";
        }
        if (component == 2) {
            return "velocity-x";
        }
        if (component == 3) {
            return "velocity-y";
        }
        if (component == ANGLE) {
            return "orientation";
        }
        if (component == OMEGA) {
            return "angular-velocity";
        }
        return "unknown";
    }

    /** Converts position and angle tolerances to their rate tolerances over this trial. */
    /** Returns the absolute error floor for a packed state component over the tested duration. */
    private static double absoluteAccuracyLimit(int component, double time) {
        if (component == 0 || component == 1) {
            return POSITION_ABSOLUTE_ERROR;
        }
        if (component == ANGLE) {
            return ANGLE_ABSOLUTE_ERROR;
        }
        if (component == 2 || component == 3) {
            return Math.max(VELOCITY_ABSOLUTE_ERROR, POSITION_ABSOLUTE_ERROR / time);
        }
        if (component == OMEGA) {
            return Math.max(ANGULAR_VELOCITY_ABSOLUTE_ERROR, ANGLE_ABSOLUTE_ERROR / time);
        }
        return OTHER_ABSOLUTE_ERROR;
    }

    /** Integrates a trial state with classical fourth-order Runge-Kutta using the supplied first sample. */
    private double[] rk4(double[] origin, double time, Derivative first) {
        double[] k1 = first.values();
        double[] k2 = forces(offset(origin, k1, time / 2), true).values();
        double[] k3 = forces(offset(origin, k2, time / 2), true).values();
        double[] k4 = forces(offset(origin, k3, time), true).values();
        double[] end = new double[origin.length];
        for (int i = 0; i < end.length; i++) end[i] = origin[i] + (k1[i] + 2 * k2[i] + 2 * k3[i] + k4[i]) * time / 6;
        return end;
    }

    /** Advances each packed state component along a sampled derivative without mutating the source. */
    private static double[] offset(double[] from, double[] derivative, double time) {
        double[] result = new double[from.length];
        for (int i = 0; i < result.length; i++) result[i] = from[i] + derivative[i] * time;
        return result;
    }

    /** Accumulates contact energy and force diagnostics from the accepted interval's RK samples. */
    private void recordNumerical(double dt, Derivative start, Derivative middle, Derivative end) {
        for (Pair pair : pairs) {
            ContactForce a = measured(start, pair);
            ContactForce b = measured(middle, pair);
            ContactForce c = measured(end, pair);
            ContactForce sample = b == null ? (c == null ? a : c) : b;
            if (sample == null) {
                continue;
            }
            double loss = (materialPower(a) + 4 * materialPower(b) + materialPower(c)) * dt / 6;
            double friction = (frictionPower(a) + 4 * frictionPower(b) + frictionPower(c)) * dt / 6;
            Contact contact = sample.contact();
            solver.force(pair.geometry(contact), contact.nx() * sample.normal() - contact.ny() * sample.tangent(), contact.ny() * sample.normal() + contact.nx() * sample.tangent(), loss, friction);
        }
    }

    /** Finds the contact force for one pair in a sampled derivative, if that pair is active. */
    private static ContactForce measured(Derivative values, Pair pair) {
        for (ContactForce force : values.contacts()) {
            if (force.contact().pair() == pair) {
                return force;
            }
        }
        return null;
    }

    /** Returns sampled material dissipation power, or zero when the pair was absent from a sample. */
    private static double materialPower(ContactForce force) { return force == null ? 0 : force.materialPower(); }
    /** Returns sampled friction dissipation power, or zero when the pair was absent from a sample. */
    private static double frictionPower(ContactForce force) { return force == null ? 0 : force.frictionPower(); }

    /**
     * Evaluates free-body derivatives and all active contact forces at a candidate state.
     * Contact-force and friction solves operate together so simultaneous contacts share the same sample.
     */
    private Derivative forces(double[] at, boolean hardSupport) {
        solver.forceEvaluation();
        double[] derivative = new double[at.length];
        for (Body body : bodies) {
            int k = body.index();
            derivative[k] = at[k + 2];
            derivative[k + 1] = at[k + 3];
            derivative[k + 2] = body.ax();
            derivative[k + 3] = body.ay();
            derivative[k + ANGLE] = at[k + OMEGA];
            derivative[k + OMEGA] = body.alpha;
        }

        List<ContactForce> normal = new ArrayList<>();
        List<Constraint> supports = new ArrayList<>();
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            Contact contact = contact(pair, at);
            if (contact.depth() < -pair.tolerance) {
                continue;
            }
            if (hardSupport && contact.depth() >= pair.capacity - pair.tolerance && contact.normalSpeed() <= SPEED_EPSILON) {
                double curvature = curvature(contact, at);
                supports.add(new Constraint(contact, -curvature, 0));
            }
            if (pair.capacity == 0) {
                continue;
            }
            double depth = Math.max(0, contact.depth());
            double closing = -contact.normalSpeed();
            Branch branch = pair.branch(depth, closing, response(contact, false));
            double force = branch.force(depth, closing);
            if (!Double.isFinite(force)) {
                throw new CollisionResolutionException("Contact restoring force cannot be represented for pair " + pair.a.body().getID() + "/" + pair.b.body().getID() + ".\n" + describeState(at));
            }
            double power = force > 0 ? branch.damping() * closing * closing : Math.max(0, -pair.spring(depth) * closing);
            force = Math.max(0, force);
            if (force > 0 || power > 0) {
                normal.add(new ContactForce(contact, force, 0, power, 0, 0));
                linearChange(derivative, contact, force, 0, 2);
            }
        }
        List<ContactForce> measured = solveCompliantFriction(normal, derivative);
        solveConstraints(supports, derivative);
        for (Constraint support : supports) {
            if (support.normal == 0 && support.tangent == 0) {
                continue;
            }
            Contact c = support.contact;
            double frictionPower = Math.max(0, -support.tangent * c.tangentSpeed());
            boolean merged = false;
            for (int i = 0; i < measured.size(); i++) {
                ContactForce previous = measured.get(i);
                if (previous.contact() == c) {
                    measured.set(i, new ContactForce(c, previous.normal() + support.normal, previous.tangent() + support.tangent, previous.materialPower(), previous.frictionPower() + frictionPower, previous.tangentDemand()));
                    merged = true;
                    break;
                }
            }
            if (!merged) {
                measured.add(new ContactForce(c, support.normal, support.tangent, 0, frictionPower, 0));
            }
        }
        return new Derivative(derivative, measured);
    }

    /** Computes normal acceleration induced by relative tangential motion on curved contact geometry. */
    private static double curvature(Contact c, double[] at) {
        Pair pair = c.pair();
        if (pair.circular) {
            int a = pair.a.index();
            int b = pair.b.index();
            double tangent = -(at[b + 2] - at[a + 2]) * c.ny() + (at[b + 3] - at[a + 3]) * c.nx();
            return c.distance() == 0 ? 0 : tangent * tangent / c.distance();
        }
        double omegaA = at[pair.a.index() + OMEGA];
        double omegaB = at[pair.b.index() + OMEGA];
        double ax = omegaA * omegaA * c.rx() - omegaB * omegaB * (c.rx() - c.x());
        double ay = omegaA * omegaA * c.ry() - omegaB * omegaB * (c.ry() - c.y());
        return ax * c.nx() + ay * c.ny();
    }

    /** Solves tangential contact forces against the current normal loads and friction limits. */
    private List<ContactForce> solveCompliantFriction(List<ContactForce> normal, double[] derivative) {
        List<FrictionState> states = new ArrayList<>();
        for (ContactForce load : normal) {
            Contact contact = load.contact();
            Pair pair = contact.pair();
            FrictionState state = new FrictionState(load);
            state.fixedSliding = pair.frictionMode == Pair.SLIDING && Math.abs(contact.tangentSpeed()) > SPEED_EPSILON;
            if (state.fixedSliding) {
                state.tangent = -Math.signum(contact.tangentSpeed()) * pair.kineticFriction * load.normal();
                linearChange(derivative, contact, 0, state.tangent, 2);
            }
            states.add(state);
        }

        for (int iteration = 0; iteration < HARD_ITERATIONS; iteration++) {
            boolean changed = false;
            for (int index = 0; index < states.size(); index++) {
                if (relaxFriction(states.get(index), derivative)) {
                    changed = true;
                }
            }
            for (int index = states.size() - 1; index >= 0; index--) {
                if (relaxFriction(states.get(index), derivative)) {
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
            solver.frictionIteration();
        }

        List<ContactForce> measured = new ArrayList<>();
        for (FrictionState state : states) {
            ContactForce load = state.load;
            Contact contact = load.contact();
            double staticLimit = contact.pair().staticFriction * load.normal();
            boolean sliding = state.fixedSliding || Math.abs(state.demand) > staticLimit;
            int mode = sliding ? Pair.SLIDING : Pair.STICKING;
            solver.frictionTrial(sliding, contact.pair().lastTrialMode != 0 && contact.pair().lastTrialMode != mode);
            contact.pair().lastTrialMode = mode;
            double power = Math.max(0, -state.tangent * contact.tangentSpeed());
            measured.add(new ContactForce(contact, load.normal(), state.tangent, load.materialPower(), power, state.demand));
        }
        return measured;
    }

    /** Performs one friction-state relaxation update and reports whether the estimate changed. */
    private boolean relaxFriction(FrictionState state, double[] derivative) {
        if (state.fixedSliding) {
            return false;
        }
        ContactForce load = state.load;
        Contact contact = load.contact();
        Pair pair = contact.pair();
        double response = response(contact, true);
        double demand = -(relative(derivative, contact, true) - response * state.tangent) / response;
        double staticLimit = pair.staticFriction * load.normal();
        boolean exceedsStatic = Math.abs(demand) > staticLimit;
        double target = exceedsStatic ? Math.signum(demand) * pair.kineticFriction * load.normal() : demand;
        state.demand = demand;
        double delta = target - state.tangent;
        if (Math.abs(delta) * response <= 1e-10) {
            return false;
        }
        linearChange(derivative, contact, 0, delta, 2);
        state.tangent = target;
        return true;
    }

    /** Evaluates the pair's current friction law and records trial state when requested. */
    private double friction(Pair pair, double demand, double normal, double slipSpeed, boolean accelerationLevel) {
        return friction(pair, demand, normal, slipSpeed, accelerationLevel, true);
    }

    /**
     * Chooses static or kinetic friction from slip and force demand, preserving the contact mode
     * across accepted segments while allowing rejected trial evaluations to remain side-effect free.
     */
    private double friction(Pair pair, double demand, double normal, double slipSpeed, boolean accelerationLevel, boolean recordTrial) {
        boolean slipping = Math.abs(slipSpeed) > SPEED_EPSILON;
        boolean exceedsStatic = Math.abs(demand) > pair.staticFriction * normal;
        boolean sliding = accelerationLevel ? pair.frictionMode == Pair.SLIDING || exceedsStatic : exceedsStatic;
        if (recordTrial && normal > 0 && pair.staticFriction > 0) {
            int mode = sliding ? 2 : 1;
            solver.frictionTrial(sliding, pair.lastTrialMode != 0 && pair.lastTrialMode != mode);
            pair.lastTrialMode = mode;
        }
        if (!sliding) {
            return demand;
        }
        double direction = slipping ? -Math.signum(slipSpeed) : Math.signum(demand);
        if (accelerationLevel && pair.frictionMode == Pair.STICKING && exceedsStatic) {
            direction = Math.signum(demand);
        }
        return direction * pair.kineticFriction * normal;
    }


    /** Counts accepted geometric contact changes; trial friction counts separately include rejected work. */
    /** Publishes contact begin/end transitions after an accepted state change. */
    private void recordContactState() {
        for (Pair pair : pairs) {
            boolean touching = pair.enabled() && contact(pair, state).depth() >= -pair.tolerance;
            if (touching != pair.wasTouching) {
                solver.contactChanged(touching);
            }
            pair.wasTouching = touching;
        }
    }

    /** Computes relative contact-point speed along the normal or tangent for the packed state. */
    private static double relative(double[] q, Contact contact, boolean tangent) {
        int a = contact.pair().a.index();
        int b = contact.pair().b.index();
        double x = q[b + 2] - q[a + 2];
        double y = q[b + 3] - q[a + 3];
        if (contact.pair().rotational) {
            x += q[a + OMEGA] * contact.ry() - q[b + OMEGA] * (contact.ry() - contact.y());
            y += q[b + OMEGA] * (contact.rx() - contact.x()) - q[a + OMEGA] * contact.rx();
        }
        return tangent ? -x * contact.ny() + y * contact.nx() : x * contact.nx() + y * contact.ny();
    }

    /** Computes inverse effective mass for a normal or tangential impulse, including lever arms. */
    private static double response(Contact c, boolean tangent) {
        Pair pair = c.pair();
        if (!pair.rotational) {
            return pair.inverse;
        }
        if (pair.circular && !tangent) {
            return pair.inverse;
        }
        double x = tangent ? -c.ny() : c.nx();
        double y = tangent ? c.nx() : c.ny();
        double a = c.rx() * y - c.ry() * x;
        double b = (c.rx() - c.x()) * y - (c.ry() - c.y()) * x;
        return pair.inverse + a * a * pair.a.inverseInertia + b * b * pair.b.inverseInertia;
    }

    /** Applies a contact-space velocity correction to both bodies and their angular components. */
    private static void linearChange(double[] q, Contact contact, double normal, double tangent, int component) {
        Pair pair = contact.pair();
        double x = contact.nx() * normal - contact.ny() * tangent;
        double y = contact.ny() * normal + contact.nx() * tangent;
        int a = pair.a.index() + component;
        int b = pair.b.index() + component;
        q[a] -= x * pair.a.inverseMass();
        q[a + 1] -= y * pair.a.inverseMass();
        q[b] += x * pair.b.inverseMass();
        q[b + 1] += y * pair.b.inverseMass();
        if (pair.rotational && component == 2) {
            q[a + 3] -= (contact.rx() * y - contact.ry() * x) * pair.a.inverseInertia;
            q[b + 3] += ((contact.rx() - contact.x()) * y - (contact.ry() - contact.y()) * x) * pair.b.inverseInertia;
        }
    }

    /** Applies a contact-space displacement through the same translational and rotational response as a normal impulse. */
    /** Applies overlap correction in generalized coordinates while accounting for contact torque arms. */
    private static void generalizedPositionChange(double[] q, Contact contact, double normal, double tangent) {
        Pair pair = contact.pair();
        double x = contact.nx() * normal - contact.ny() * tangent;
        double y = contact.ny() * normal + contact.nx() * tangent;
        int a = pair.a.index();
        int b = pair.b.index();
        q[a] -= x * pair.a.inverseMass();
        q[a + 1] -= y * pair.a.inverseMass();
        q[b] += x * pair.b.inverseMass();
        q[b + 1] += y * pair.b.inverseMass();
        if (pair.rotational) {
            q[a + ANGLE] -= (contact.rx() * y - contact.ry() * x) * pair.a.inverseInertia;
            q[b + ANGLE] += ((contact.rx() - contact.x()) * y - (contact.ry() - contact.y()) * x) * pair.b.inverseInertia;
        }
    }

    /** Resolves contacts at non-deformable limits, including material failure and rigid fallback. */
    private void enforceHardLimits(double horizon) {
        List<Contact> touching = hardContacts(state);
        if (touching.isEmpty()) {
            return;
        }
        boolean needsResolution = false;
        Derivative supporting = null;
        for (Contact c : touching) {
            if (c.depth() - c.pair().capacity > c.pair().tolerance || c.normalSpeed() < -SPEED_EPSILON) {
                needsResolution = true;
            }
            if (supporting == null && horizon > 0 && c.normalSpeed() <= SPEED_EPSILON && (c.pair().ma.breakable() || c.pair().mb.breakable())) {
                supporting = forces(state, true);
            }
        }
        if (!needsResolution && supporting == null) {
            return;
        }
        failSurfaces(touching, supporting);
        if (!needsResolution) {
            return;
        }
        correctOverlaps();
        List<Constraint> constraints = new ArrayList<>();
        boolean closing = false;
        for (Contact contact : hardContacts(state)) {
            Pair pair = contact.pair();
            if (contact.normalSpeed() < -SPEED_EPSILON) {
                closing = true;
            }
            double target = -pair.restitution * Math.min(0, contact.normalSpeed());
            constraints.add(new Constraint(contact, target, 0));
        }
        if (!closing) {
            return;
        }
        solveConstraints(constraints, state);
        solver.event();
        if (!solver.observing()) {
            return;
        }
        for (Constraint constraint : constraints) {
            if (constraint.normal == 0 && constraint.tangent == 0) {
                continue;
            }
            Contact c = constraint.contact;
            double jx = c.nx() * constraint.normal - c.ny() * constraint.tangent;
            double jy = c.ny() * constraint.normal + c.nx() * constraint.tangent;
            double normalLoss = -constraint.normal * (c.normalSpeed() + relative(state, c, false)) * 0.5;
            double tangentialLoss = -constraint.tangent * (c.tangentSpeed() + relative(state, c, true)) * 0.5;
            solver.impulse(c.pair().geometry(c), jx, jy, normalLoss, tangentialLoss);
        }
    }

    /** Collects contacts that have reached the sum of their available deformation capacities. */
    private List<Contact> hardContacts(double[] at) {
        List<Contact> touching = new ArrayList<>();
        for (Pair pair : pairs) {
            if (!pair.enabled()) {
                continue;
            }
            Contact contact = contact(pair, at);
            if (contact.depth() >= pair.capacity - pair.tolerance) {
                touching.add(contact);
            }
        }
        return touching;
    }

    /** Applies breakable-body failure only after checking whether the remaining contact can be supported. */
    private void failSurfaces(List<Contact> touching, Derivative supporting) {
        var failing = new java.util.LinkedHashMap<Body, Contact>();
        for (Contact contact : touching) {
            Pair pair = contact.pair();
            if (contact.depth() <= pair.capacity + pair.tolerance && contact.normalSpeed() >= -SPEED_EPSILON && !needsRigidSupport(contact, supporting)) {
                continue;
            }
            if (pair.ma.breakable()) {
                failing.putIfAbsent(pair.a, contact);
            }
            if (pair.mb.breakable()) {
                failing.putIfAbsent(pair.b, contact);
            }
        }
        if (failing.isEmpty()) {
            return;
        }
        for (var entry : failing.entrySet()) {
            Contact c = entry.getValue();
            Pair pair = c.pair();
            Body body = entry.getKey();
            Body other = body == pair.a ? pair.b : pair.a;
            solver.fail(body.body(), other.body(), c.depth(), pair.capacity, pair.geometry(c));
            solver.event();
        }
        if (solver.observing()) {
            for (Pair pair : pairs) {
                if (pair.enabled() || !(failing.containsKey(pair.a) || failing.containsKey(pair.b))) {
                    continue;
                }
                Contact c = contact(pair, state);
                double energy = CollisionSolver.elastic(pair.ma, pair.mb, c.depth());
                if (energy > 0) {
                    solver.force(pair.geometry(c), 0, 0, energy, 0);
                }
            }
        }
        // A failure handler may replace a surface immediately; subsequent contact
        // calculations in this same interval must use the replacement material.
        for (Pair pair : pairs) pair.refreshMaterial();
    }

    /** Checks whether a zero-closing-speed hard contact still needs a rigid support impulse. */
    private static boolean needsRigidSupport(Contact contact, Derivative supporting) {
        if (supporting == null || contact.normalSpeed() > SPEED_EPSILON) {
            return false;
        }
        Pair pair = contact.pair();
        if (!pair.ma.breakable() && !pair.mb.breakable()) {
            return false;
        }
        ContactForce load = measured(supporting, pair);
        if (load == null) {
            return false;
        }
        double closing = -contact.normalSpeed();
        double spring = pair.capacity == 0 ? 0 : Math.max(0, pair.branch(contact.depth(), closing).force(contact.depth(), closing));
        return (load.normal() - spring) * pair.inverse > 1e-10;
    }

    /** Iteratively removes residual hard penetration while applying paired generalized corrections. */
    private void correctOverlaps() {
        for (int iteration = 0; iteration < HARD_ITERATIONS; iteration++) {
            List<Contact> overlap = new ArrayList<>();
            for (Contact c : hardContacts(state)) {
                if (c.depth() - c.pair().capacity > c.pair().tolerance) {
                    overlap.add(c);
                }
            }
            if (overlap.isEmpty()) {
                return;
            }
            int[] degree = new int[bodies.length];
            for (Contact c : overlap) {
                degree[c.pair().a.index() / STRIDE]++;
                degree[c.pair().b.index() / STRIDE]++;
            }
            for (Contact c : overlap) {
                Pair pair = c.pair();
                int share = Math.max(degree[pair.a.index() / STRIDE], degree[pair.b.index() / STRIDE]);
                linearChange(state, c, (c.depth() - pair.capacity) / pair.inverse / share, 0, 0);
            }
        }
        // Initial coincident or dense penetrations may have no common local linear correction.
        // Keep the fallback canonical by persistent ID and leave velocity handling to the batch.
        for (Body body : bodies) {
            double previous;
            do {
                previous = state[body.index()];
                for (Pair pair : pairs) {
                    if (pair.b != body || !pair.enabled()) {
                        continue;
                    }
                    Contact contact = contact(pair, state);
                    if (contact.depth() - pair.capacity <= pair.tolerance) {
                        continue;
                    }
                    double radius = pair.radius - pair.capacity;
                    double height = Math.abs(contact.y());
                    double chord = Math.sqrt(Math.max(0, radius - height)) * Math.sqrt(radius + height);
                    state[body.index()] += chord - contact.x() + pair.tolerance;
                }
            } while (state[body.index()] > previous);
        }
    }

    /** Jacobi relaxation computes all increments from the same state before applying a batch. */
    /** Solves a coupled set of hard-contact constraints in a stable body/pair ordering. */
    private void solveConstraints(List<Constraint> constraints, double[] values) {
        if (constraints.isEmpty()) {
            return;
        }
        int[] degree = new int[bodies.length];
        for (Constraint constraint : constraints) {
            Pair pair = constraint.contact.pair();
            degree[pair.a.index() / STRIDE]++;
            degree[pair.b.index() / STRIDE]++;
        }
        for (int iteration = 0; iteration < HARD_ITERATIONS; iteration++) {
            solver.constraintIteration();
            boolean changed = false;
            for (Constraint constraint : constraints) {
                Contact c = constraint.contact;
                Pair pair = c.pair();
                int share = Math.max(degree[pair.a.index() / STRIDE], degree[pair.b.index() / STRIDE]);
                double target = constraint.targetNormal - relative(values, c, false);
                double normal = Math.max(0, constraint.normal + target / response(c, false) / share);
                double demand = constraint.tangent + (constraint.targetTangent - relative(values, c, true)) / response(c, true);
                double tangent = constraint.tangent + (friction(pair, demand, normal, relative(values, c, true), false) - constraint.tangent) / share;
                constraint.deltaNormal = normal - constraint.normal;
                constraint.deltaTangent = tangent - constraint.tangent;
                if (Math.abs(constraint.deltaNormal) * response(c, false) + Math.abs(constraint.deltaTangent) * response(c, true) > 1e-11) {
                    changed = true;
                }
            }
            for (Constraint constraint : constraints) {
                linearChange(values, constraint.contact, constraint.deltaNormal, constraint.deltaTangent, 2);
                constraint.normal += constraint.deltaNormal;
                constraint.tangent += constraint.deltaTangent;
            }
            if (!changed) {
                break;
            }
        }
    }

    /** Accumulates normal and tangential impulses for one coupled hard-contact constraint. */
    private static final class Constraint {
        final Contact contact;
        final double targetNormal;
        final double targetTangent;
        double normal;
        double tangent;
        double deltaNormal;
        double deltaTangent;

        /** Creates a constraint with the requested contact-point velocity targets. */
        Constraint(Contact contact, double targetNormal, double targetTangent) {
            this.contact = contact;
            this.targetNormal = targetNormal;
            this.targetTangent = targetTangent;
        }
    }

    /** Cached body properties and the interval-start world state used by the packed solver arrays. */
    private static final class Body {
        private final PhysicalBody body;
        private final int index;
        private final double mass;
        private final double inverseMass;
        private final Collider collider;
        private final CollisionMaterial material;
        private final Geometry geometry;
        private final boolean massGeometry;
        private final double centerX;
        private final double centerY;
        private final double inverseInertia;
        private final double radius;
        private final double sweepRadius;
        private final double staticFriction;
        private final double kineticFriction;
        private double x;
        private double y;
        private double ax;
        private double ay;
        private double heading;
        private double alpha;
        private boolean angularContact;

        /** Captures properties used to detect cache invalidation and calculate contact response. */
        Body(PhysicalBody body, int index) {
            this.body = body;
            this.index = index;
            mass = body.getMass();
            inverseMass = 1 / mass;
            collider = body.getCollider();
            material = collider == null ? null : collider.getMaterial();
            geometry = collider == null ? null : collider.getGeometry();
            var center = body.getCenterOfMass();
            centerX = center.x();
            centerY = center.y();
            massGeometry = body.getMassGeometry() != null;
            radius = collider == null ? 0 : collider.getRadius() + Math.hypot(centerX, centerY);
            sweepRadius = geometry instanceof Circle ? Math.hypot(centerX, centerY) : radius;
            inverseInertia = 1 / body.getMomentOfInertia();
            staticFriction = collider == null ? 0 : collider.getStaticFriction();
            kineticFriction = collider == null ? 0 : collider.getKineticFriction();
        }

        /** Checks object identity and every cached property used to construct collision pairs. */
        boolean matches(PhysicalBody candidate) {
            if (candidate != body || candidate.getMass() != mass || candidate.getCollider() != collider) {
                return false;
            }
            var center = body.getCenterOfMass();
            if (1 / body.getMomentOfInertia() != inverseInertia || center.x() != centerX || center.y() != centerY || (body.getMassGeometry() != null) != massGeometry) {
                return false;
            }
            return collider == null || (collider.getMaterial() == material && collider.getGeometry().equals(geometry) && collider.getStaticFriction() == staticFriction && collider.getKineticFriction() == kineticFriction);
        }

        /** Samples the interval-start inertial pose and acceleration from the current prepared loads. */
        void reset() {
            var position = body.getPosition();
            var force = body.getAccumulatedForceRef();
            x = position.x;
            y = position.y;
            ax = force.x / mass;
            ay = force.y / mass;
            heading = body.getHeading().getTheta();
            alpha = body.getAccumulatedTorque() / body.getMomentOfInertia();
        }

        PhysicalBody body() { return body; }
        int index() { return index; }
        double x() { return x; }
        double y() { return y; }
        double ax() { return ax; }
        double ay() { return ay; }
        double inverseMass() { return inverseMass; }
    }

    /** Persistent pair workspace containing material response and friction mode across accepted segments. */
    private static final class Pair {
        static final int STICKING = 1;
        static final int SLIDING = 2;
        final CollisionSolver solver;
        final Body a;
        final Body b;
        final boolean circular;
        final boolean rotational;
        CollisionMaterial ma;
        CollisionMaterial mb;
        final double radius;
        double tolerance;
        double capacity;
        final double inverse;
        final double staticFriction;
        final double kineticFriction;
        double restitution;
        double share;
        double kink;
        int lastTrialMode;
        int frictionMode = STICKING;
        boolean wasTouching;

        /** Precomputes the pair's shape, friction, and effective-mass information. */
        Pair(CollisionSolver solver, Body a, Body b) {
            this.solver = solver;
            this.a = a;
            this.b = b;
            Collider ca = a.body().getCollider();
            Collider cb = b.body().getCollider();
            radius = a.radius + b.radius;
            circular = a.geometry instanceof Circle && b.geometry instanceof Circle && a.centerX == 0 && a.centerY == 0 && b.centerX == 0 && b.centerY == 0;
            rotational = !circular || a.massGeometry || b.massGeometry || a.body().getAngularVelocity() != 0 || b.body().getAngularVelocity() != 0;
            if (rotational) {
                a.angularContact = true;
                b.angularContact = true;
            }
            tolerance = CollisionSolver.tolerance(a.body(), b.body());
            inverse = a.inverseMass() + b.inverseMass();
            staticFriction = Math.sqrt(ca.getStaticFriction()) * Math.sqrt(cb.getStaticFriction());
            kineticFriction = Math.sqrt(ca.getKineticFriction()) * Math.sqrt(cb.getKineticFriction());
            refreshMaterial();
        }

        /** Refreshes material limits, including temporary material changes after a pending failure. */
        void refreshMaterial() {
            ma = solver == null ? a.body().getCollider().getMaterial() : solver.materialFor(a.body());
            mb = solver == null ? b.body().getCollider().getMaterial() : solver.materialFor(b.body());
            capacity = ma.maxCompression() + mb.maxCompression();
            restitution = Math.max(ma.restitution(), mb.restitution());
            share = CollisionSolver.shareOfA(ma, mb);
            kink = share > 0 && share < 1 ? Math.min(ma.maxCompression() / share, mb.maxCompression() / (1 - share)) : capacity;
        }

        /** Returns whether both colliders remain eligible for contact in this trial interval. */
        boolean enabled() {
            if (solver == null) {
                return CollisionSolver.participates(a.body()) && CollisionSolver.participates(b.body());
            }
            return solver.participatesInCurrentInterval(a.body()) && solver.participatesInCurrentInterval(b.body());
        }

        /** Computes the restoring force at a depth shared according to the two material limits. */
        double spring(double depth) {
            double total = Math.max(0, Math.min(depth, capacity));
            double ca = CollisionSolver.compressionA(ma, mb, total);
            return Math.max(ma.stiffness() * ca, mb.stiffness() * (total - ca));
        }

        /** Selects the local linear spring branch using translational inverse mass. */
        Branch branch(double depth, double closing) {
            return branch(depth, closing, inverse);
        }

        /**
         * Computes stiffness, preload and damping for the current compression branch. Once one
         * material reaches its limit, the other receives further compression; restitution adds
         * damping based on the supplied effective inverse mass.
         */
        Branch branch(double depth, double closing, double effectiveInverseMass) {
            if (capacity == 0) {
                return new Branch(0, 0, 0);
            }
            if (depth >= capacity && closing >= 0) {
                return new Branch(0, spring(capacity), 0);
            }
            double weight = share;
            if (kink < capacity && (depth > kink || (depth == kink && closing > 0))) {
                weight = ma.maxCompression() / share <= mb.maxCompression() / (1 - share) ? 0 : 1;
            }
            double k = weight == 0 ? mb.stiffness() : ma.stiffness() * weight;
            double offset = weight == share ? 0 : spring(kink) - k * kink;
            double c = ma.damping() * weight * weight + mb.damping() * (1 - weight) * (1 - weight);
            if (restitution < 1) {
                double logarithm = restitution == 0 ? Double.POSITIVE_INFINITY : -Math.log(restitution);
                double ratio = restitution == 0 ? 1 : logarithm / Math.hypot(Math.PI, logarithm);
                c += 2 * ratio * Math.sqrt(k) / Math.sqrt(effectiveInverseMass);
            }
            return new Branch(k, offset, c);
        }

        /** Converts sampled contact points and compression into the diagnostic pair representation. */
        CollisionDiagnostics.Geometry geometry(Contact c) {
            if (!circular) {
                double offsetA = c.planeA() - c.compressionA() - c.rx() * c.nx() - c.ry() * c.ny();
                double offsetB = c.planeB() + c.compressionB() - c.rx() * c.nx() - c.ry() * c.ny();
                return new CollisionDiagnostics.Geometry(new CollisionDiagnostics.Pair(a.body().getID(), b.body().getID()), c.nx(), c.ny(), c.compressionA(), c.compressionB(), c.rx() + offsetA * c.nx(), c.ry() + offsetA * c.ny(), c.rx() - c.x() + offsetB * c.nx(), c.ry() - c.y() + offsetB * c.ny());
            }
            return CollisionSolver.geometry(a.body(), b.body(), c.nx(), c.ny(), c.depth());
        }
    }

    /** Effective spring response for the current contact, including preload and dashpot terms. */
    private record Branch(double k, double preload, double damping) {
        /** Evaluates the branch's spring and damping force for depth and closing speed. */
        double force(double depth, double closing) { return k * depth + preload + damping * closing; }
    }

    /** One sampled contact in interval-relative coordinates, with point arms and per-body compression. */
    private record Contact(Pair pair, double x, double y, double nx, double ny, double distance, double depth, double normalSpeed, double tangentSpeed, double rx, double ry, double planeA, double planeB, double compressionA, double compressionB) { }

    /** Normal/tangential force and dissipation terms for one contact derivative sample. */
    private record ContactForce(Contact contact, double normal, double tangent, double materialPower, double frictionPower, double tangentDemand) { }

    private static final class FrictionState {
        final ContactForce load;
        boolean fixedSliding;
        double tangent;
        double delta;
        double demand;

        FrictionState(ContactForce load) { this.load = load; }
    }

    /** Small static-friction capture impulse and its corresponding dissipated energy. */
    private record CapturedSlip(Contact contact, double impulse, double energyLoss) { }

    /** Packed kinematic derivative and contact forces sampled at one candidate state. */
    private record Derivative(double[] values, List<ContactForce> contacts) { }
}
