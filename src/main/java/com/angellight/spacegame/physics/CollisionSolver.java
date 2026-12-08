package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.DoubleConsumer;
import java.util.function.Consumer;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.snapshot.CollisionSnapshot;

/** Advances circle contacts over an authoritative interval and owns their derived geometry and diagnostics. */
public final class CollisionSolver {
    private final PhysicsRegistry physics;
    private final List<MaterialFailure> failures = new ArrayList<>();
    private final List<PendingFailure> pendingFailures = new ArrayList<>();
    private final Set<PhysicalBody> pendingFailureBodies = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<PhysicalBody> wreckBodies = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<PhysicalBody, CollisionMaterial> pendingFailureMaterials = new IdentityHashMap<>();
    private final Set<Collider> compressed = new HashSet<>();
    private CollisionDiagnostics diagnostics;
    private ContactInterval interval;
    private Consumer<MaterialFailure> failureHandler;
    private long trajectoryChecks;
    private long events;
    private long analyticalSegments;
    private long numericalSegments;
    private long rejectedSegments;
    private long forceEvaluations;
    private long sweepLimitHits;
    private long constraintIterations;
    private long frictionIterations;
    private long staticFrictionTrials;
    private long kineticFrictionTrials;
    private long frictionTransitions;
    private long contactBegins;
    private long separations;

    public CollisionSolver(PhysicsRegistry physics) {
        this.physics = Objects.requireNonNull(physics, "physics");
        for (PhysicalBody body : physics.bodies) {
            if (body.getCollider() != null) {
                body.getCollider().clearContactPlanes();
            }
        }
        rebuildGeometry();
    }

    /** Receives failures after their containing physics interval has committed. */
    public void setFailureHandler(Consumer<MaterialFailure> handler) {
        failureHandler = handler;
    }

    /** Keeps a failed spacecraft surface active because its failure handler converts it into a wreck. */
    public void preserveSurfaceAfterFailure(PhysicalBody body) {
        wreckBodies.add(Objects.requireNonNull(body, "body"));
    }

    /** Starts a new reporting window. Observation never changes solver choices. */
    public void beginUpdate(boolean observeContacts) {
        trajectoryChecks = events = analyticalSegments = numericalSegments = rejectedSegments = 0;
        forceEvaluations = sweepLimitHits = constraintIterations = frictionIterations = staticFrictionTrials = kineticFrictionTrials = frictionTransitions = contactBegins = separations = 0;
        if (observeContacts && diagnostics == null) {
            diagnostics = new CollisionDiagnostics();
        }
        if (!observeContacts) {
            diagnostics = null;
        }
        if (diagnostics != null) {
            diagnostics.beginUpdate();
        }
    }

    /** Counts candidate/event work across the latest outer update. */
    public Work work() {
        return new Work(trajectoryChecks, events, analyticalSegments, numericalSegments, rejectedSegments, forceEvaluations, sweepLimitHits, constraintIterations, frictionIterations, staticFrictionTrials, kineticFrictionTrials, frictionTransitions, contactBegins, separations);
    }

    /**
     * Counts accepted integration work and search cost. Friction trials/transitions
     * include rejected RK stages; contact begins/separations count accepted states.
     * Sweep limits are conservative-search continuations, not missed collisions.
     */
    public record Work(long trajectoryChecks, long events, long analyticalSegments, long numericalSegments, long rejectedSegments, long forceEvaluations, long sweepLimitHits, long constraintIterations, long frictionIterations, long staticFrictionTrials, long kineticFrictionTrials, long frictionTransitions, long contactBegins, long separations) {
    }

    /** Counts one contact-force evaluation, including rejected numerical trials. */
    void forceEvaluation() {
        forceEvaluations++;
    }
    /** Counts a conservative sweep search that reached its iteration limit. */
    void sweepLimit() {
        sweepLimitHits++;
    }
    /** Counts one coupled rigid-contact constraint iteration. */
    void constraintIteration() {
        constraintIterations++;
    }
    /** Counts one relaxation iteration for simultaneous contact friction. */
    void frictionIteration() {
        frictionIterations++;
    }
    /** Counts a trial's friction mode and any proposed transition. */
    void frictionTrial(boolean sliding, boolean changed) {
        if (sliding) {
            kineticFrictionTrials++;
        } else {
            staticFrictionTrials++;
        }
        if (changed) {
            frictionTransitions++;
        }
    }
    /** Counts an accepted transition into contact or separation. */
    void contactChanged(boolean touching) {
        if (touching) {
            contactBegins++;
        } else {
            separations++;
        }
    }

    /**
     * Samples the instantaneous prepared forces without consuming them. The continuous
     * solver integrates compliant forces later, together with the held external load.
     */
    public void observePreparedForces(double dt, double time, DoubleConsumer observer) {
        if (!mayTouch(0)) {
            observer.accept(time);
            return;
        }
        ContactInterval current = interval();
        try {
            current.observe(dt, time, observer);
        } catch (CollisionResolutionException failure) {
            throw failure;
        } catch (IllegalStateException | ArithmeticException failure) {
            throw current.numericalFailure("prepared-force observation", failure);
        }
    }

    /** Consumes the prepared external forces and advances translation and rotation once. */
    public void advance(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("Collision timestep must be positive and finite");
        }
        if (diagnostics != null) {
            diagnostics.beginForcePass();
        }
        if (!mayTouch(seconds)) {
            clearGeometry();
            physics.update(seconds);
            return;
        }
        ContactInterval current = interval();
        beginFailureTransaction();
        try {
            current.advance(seconds);
        } catch (CollisionResolutionException failure) {
            abortFailureTransaction();
            throw failure;
        } catch (IllegalStateException | ArithmeticException failure) {
            abortFailureTransaction();
            throw current.numericalFailure("continuous contact integration", failure);
        }
        commitFailureTransaction();
        rebuildGeometry();
    }

    /** Enforces existing hard overlaps and closing constraints without advancing time. */
    public void resolve() {
        ContactInterval current = interval();
        beginFailureTransaction();
        try {
            current.resolveExisting();
        } catch (RuntimeException failure) {
            abortFailureTransaction();
            throw failure;
        }
        commitFailureTransaction();
        rebuildGeometry();
    }

    /** Reuses the interval workspace only while the registered body identities and ordering match. */
    private ContactInterval interval() {
        if (interval == null || !interval.matches(physics)) {
            interval = new ContactInterval(this, physics);
        }
        interval.reset();
        return interval;
    }

    /** Returns each material failure once; the registered handler may preserve its surface. */
    public List<MaterialFailure> drainFailures() {
        List<MaterialFailure> result = List.copyOf(failures);
        failures.clear();
        return result;
    }

    /** Returns final geometry and material observations from the latest observed update. */
    public Map<Long, CollisionSnapshot> captureDiagnostics() {
        if (diagnostics == null) {
            return Map.of();
        }
        List<CollisionDiagnostics.Geometry> active = new ArrayList<>();
        for (int i = 0; i < physics.bodies.size(); i++) {
            PhysicalBody a = physics.bodies.get(i);
            if (!participates(a)) {
                continue;
            }
            for (int j = i + 1; j < physics.bodies.size(); j++) {
                PhysicalBody b = physics.bodies.get(j);
                if (!participates(b)) {
                    continue;
                }
                if (a.getID() > b.getID()) {
                    addCurrentGeometry(active, b, a);
                } else {
                    addCurrentGeometry(active, a, b);
                }
            }
        }
        return diagnostics.capture(physics, active);
    }

    /** Adds one touching pair's present geometry to the diagnostic capture. */
    private static void addCurrentGeometry(List<CollisionDiagnostics.Geometry> active, PhysicalBody a, PhysicalBody b) {
        CollisionDiagnostics.Geometry geometry = currentGeometry(a, b);
        if (geometry != null) {
            active.add(geometry);
        }
    }

    /** Uses a circular fast path where exact, otherwise asks the interval geometry code. */
    private static CollisionDiagnostics.Geometry currentGeometry(PhysicalBody a, PhysicalBody b) {
        double x = b.getPosition().x - a.getPosition().x;
        double y = b.getPosition().y - a.getPosition().y;
        double distance = Math.hypot(x, y);
        double depth = radius(a, b) - distance;
        if (depth < -tolerance(a, b)) {
            return null;
        }
        if (centeredCircle(a) && centeredCircle(b)) {
            return geometry(a, b, distance == 0 ? 1 : x / distance, distance == 0 ? 0 : y / distance, depth);
        }
        return ContactInterval.currentGeometry(a, b);
    }

    /** Identifies a centered circle for pair geometry that needs no oriented-shape query. */
    private static boolean centeredCircle(PhysicalBody body) {
        return body.getCollider().getGeometry() instanceof Circle && body.getCenterOfMass().x() == 0 && body.getCenterOfMass().y() == 0;
    }

    /** Conservatively tests whether any collider pair could meet during this prepared interval. */
    private boolean mayTouch(double dt) {
        for (int i = 0; i < physics.bodies.size(); i++) {
            PhysicalBody a = physics.bodies.get(i);
            if (!participates(a)) {
                continue;
            }
            for (int j = i + 1; j < physics.bodies.size(); j++) {
                PhysicalBody b = physics.bodies.get(j);
                if (!participates(b)) {
                    continue;
                }
                checked();
                double radius = radius(a, b) + tolerance(a, b);
                var pa = a.getPosition();
                var pb = b.getPosition();
                var va = a.getVelocity();
                var vb = b.getVelocity();
                var fa = a.getAccumulatedForceRef();
                var fb = b.getAccumulatedForceRef();
                // Includes both the continuous flight and the unchanged free-flight Euler endpoint.
                double reachX = (Math.abs(vb.x - va.x) + Math.abs(fb.x / b.getMass() - fa.x / a.getMass()) * dt) * dt;
                if (Math.abs(pb.x - pa.x) > radius + reachX) {
                    continue;
                }
                double reachY = (Math.abs(vb.y - va.y) + Math.abs(fb.y / b.getMass() - fa.y / a.getMass()) * dt) * dt;
                if (Math.abs(pb.y - pa.y) <= radius + reachY) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns whether the body has an active collider eligible for contact. */
    static boolean participates(PhysicalBody body) {
        Collider collider = body.getCollider();
        return collider != null && !collider.isFailed();
    }

    /** Excludes pending failures from this trial unless the body retains a wreck surface. */
    boolean participatesInCurrentInterval(PhysicalBody body) {
        return participates(body) && (!pendingFailureBodies.contains(body) || wreckBodies.contains(body));
    }

    /** Calculates contact tolerance in meters from the bodies' coordinate precision. */
    static double tolerance(PhysicalBody a, PhysicalBody b) {
        var p = a.getPosition();
        var q = b.getPosition();
        double coordinate = Math.max(Math.max(Math.ulp(p.x), Math.ulp(p.y)), Math.max(Math.ulp(q.x), Math.ulp(q.y)));
        return Math.max(1e-9, 2 * Math.max(coordinate, Math.ulp(radius(a, b))));
    }

    /** Returns combined conservative collider radii, including center-of-mass offsets. */
    static double radius(PhysicalBody a, PhysicalBody b) {
        var ca = a.getCenterOfMass();
        var cb = b.getCenterOfMass();
        double sum = a.getCollider().getRadius() + b.getCollider().getRadius() + Math.hypot(ca.x(), ca.y()) + Math.hypot(cb.x(), cb.y());
        if (!Double.isFinite(sum)) {
            throw new IllegalStateException("Combined collision radius must be finite");
        }
        return sum;
    }

    /** Returns A's stiffness-weighted share of compression before either material reaches its limit. */
    static double shareOfA(CollisionMaterial a, CollisionMaterial b) {
        if (a.maxCompression() == 0) {
            return 0;
        }
        if (b.maxCompression() == 0) {
            return 1;
        }
        double scale = Math.max(a.stiffness(), b.stiffness());
        double ka = a.stiffness() / scale;
        double kb = b.stiffness() / scale;
        return kb / (ka + kb);
    }

    /** Allocates overlap depth to A while respecting both materials' maximum compression. */
    static double compressionA(CollisionMaterial a, CollisionMaterial b, double depth) {
        double total = Math.max(0, Math.min(depth, a.maxCompression() + b.maxCompression()));
        return Math.max(total - b.maxCompression(), Math.min(total * shareOfA(a, b), a.maxCompression()));
    }

    /** Returns elastic energy in joules stored by both compressed materials. */
    static double elastic(CollisionMaterial a, CollisionMaterial b, double depth) {
        double x = compressionA(a, b, depth);
        double y = Math.max(0, Math.min(depth, a.maxCompression() + b.maxCompression())) - x;
        return 0.5 * a.stiffness() * x * x + 0.5 * b.stiffness() * y * y;
    }

    /** Builds centered-circle diagnostic geometry from a world normal and overlap depth. */
    static CollisionDiagnostics.Geometry geometry(PhysicalBody a, PhysicalBody b, double nx, double ny, double depth) {
        Collider ca = a.getCollider();
        Collider cb = b.getCollider();
        double ax = compressionA(ca.getMaterial(), cb.getMaterial(), depth);
        double bx = Math.max(0, Math.min(depth, ca.getMaterial().maxCompression() + cb.getMaterial().maxCompression())) - ax;
        return new CollisionDiagnostics.Geometry(new CollisionDiagnostics.Pair(a.getID(), b.getID()), nx, ny, ax, bx, nx * (ca.getRadius() - ax), ny * (ca.getRadius() - ax), -nx * (cb.getRadius() - bx), -ny * (cb.getRadius() - bx));
    }

    /** Queues material failure for commit after the collision interval succeeds. */
    void fail(PhysicalBody body, PhysicalBody other, double demand, double available, CollisionDiagnostics.Geometry geometry) {
        if (body.getCollider().isFailed() || !pendingFailureBodies.add(body)) {
            return;
        }
        CollisionMaterial material = body.getCollider().getMaterial();
        pendingFailureMaterials.put(body, new CollisionMaterial(material.stiffness(), material.damping(), material.maxCompression(), false, material.restitution()));
        pendingFailures.add(new PendingFailure(body, other, Math.max(demand, available), available, geometry));
    }

    /** Returns the pending trial material or the body's current collider material. */
    CollisionMaterial materialFor(PhysicalBody body) {
        CollisionMaterial pending = pendingFailureMaterials.get(body);
        return pending == null ? body.getCollider().getMaterial() : pending;
    }

    /** Returns whether this body has a material failure awaiting interval commit. */
    boolean failurePending(PhysicalBody body) {
        return pendingFailureBodies.contains(body);
    }

    /** Starts a pending material-failure batch that is committed only after a solver interval succeeds. */
    private void beginFailureTransaction() {
        pendingFailures.clear();
        pendingFailureBodies.clear();
        pendingFailureMaterials.clear();
    }

    /** Discards uncommitted material changes and callbacks when interval resolution fails. */
    private void abortFailureTransaction() {
        pendingFailures.clear();
        pendingFailureBodies.clear();
        pendingFailureMaterials.clear();
    }

    /** Applies deferred collider failures and invokes callbacks after successful interval resolution. */
    private void commitFailureTransaction() {
        List<PendingFailure> committed = List.copyOf(pendingFailures);
        beginFailureTransaction();
        for (PendingFailure pending : committed) {
            if (pending.body().getCollider().isFailed()) {
                continue;
            }
            pending.body().getCollider().fail();
            MaterialFailure failure = new MaterialFailure(pending.body().getID(), pending.other().getID(), pending.demand(), pending.available());
            failures.add(failure);
            if (diagnostics != null) {
                diagnostics.recordFailure(pending.geometry(), failure);
            }
            if (failureHandler != null) {
                failureHandler.accept(failure);
            }
        }
    }

    /** Returns whether contact diagnostics are enabled for the current update. */
    boolean observing() {
        return diagnostics != null;
    }

    /** Records a sampled force and its dissipation when diagnostic observation is enabled. */
    void force(CollisionDiagnostics.Geometry geometry, double fx, double fy, double materialLoss, double frictionLoss) {
        if (diagnostics != null) {
            diagnostics.recordForce(geometry, fx, fy, materialLoss, frictionLoss);
        }
    }

    /** Records friction energy dissipated by an accepted contact operation. */
    void frictionDissipation(CollisionDiagnostics.Geometry geometry, double energy) {
        if (diagnostics != null) {
            diagnostics.recordFrictionDissipation(geometry, energy);
        }
    }

    /** Records a contact impulse and its associated energy losses. */
    void impulse(CollisionDiagnostics.Geometry geometry, double x, double y, double normalLoss, double frictionLoss) {
        if (diagnostics != null) {
            diagnostics.recordImpulse(geometry, x, y, normalLoss, frictionLoss);
        }
    }

    /** Counts a candidate trajectory or pair check. */
    void checked() {
        trajectoryChecks++;
    }
    /** Counts a detected collision event. */
    void event() {
        events++;
    }
    /** Counts an accepted analytic contact segment. */
    void analytical() {
        analyticalSegments++;
    }
    /** Counts an accepted numerical contact segment. */
    void numerical() {
        numericalSegments++;
    }
    /** Counts a rejected numerical trial segment. */
    void rejected() {
        rejectedSegments++;
    }

    /** Removes the previous interval's contact planes before rebuilding effective geometry. */
    private void clearGeometry() {
        for (Collider collider : compressed)
            collider.clearContactPlanes();
        compressed.clear();
    }

    /** Recreates directional compression planes from the current touching body pairs. */
    private void rebuildGeometry() {
        clearGeometry();
        for (int i = 0; i < physics.bodies.size(); i++) {
            PhysicalBody a = physics.bodies.get(i);
            if (!participates(a)) {
                continue;
            }
            for (int j = i + 1; j < physics.bodies.size(); j++) {
                PhysicalBody b = physics.bodies.get(j);
                if (!participates(b)) {
                    continue;
                }
                var ma = a.getCollider().getMaterial();
                var mb = b.getCollider().getMaterial();
                if (ma.maxCompression() + mb.maxCompression() == 0) {
                    continue;
                }
                var geometry = currentGeometry(a, b);
                if (geometry == null) {
                    continue;
                }
                addPlane(a, geometry.nx(), geometry.ny(), geometry.compressionA());
                addPlane(b, -geometry.nx(), -geometry.ny(), geometry.compressionB());
            }
        }
    }

    private record PendingFailure(PhysicalBody body, PhysicalBody other, double demand, double available, CollisionDiagnostics.Geometry geometry) {
    }

    /** Stores one contact's compression plane in the collider's local undeformed axes. */
    private void addPlane(PhysicalBody body, double nx, double ny, double depth) {
        if (depth <= 0) {
            return;
        }
        Collider collider = body.getCollider();
        compressed.add(collider);
        var heading = body.getHeading();
        double x = heading.getCos() * nx + heading.getSin() * ny;
        double y = -heading.getSin() * nx + heading.getCos() * ny;
        collider.addContactPlane(new Collider.ContactPlane(x, y, depth, collider.getGeometry().support(x, y)));
    }
}
