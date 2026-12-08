package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Accumulates contact measurements independently of the forces and impulses used by the solver. */
final class CollisionDiagnostics {
    private final Map<Pair, Sample> samples = new LinkedHashMap<>();
    private final Map<Long, MaterialFailure> failures = new HashMap<>();
    private final Map<Long, Transfer> transfers = new HashMap<>();
    private int forcePass;

    /** Clears transient contact samples for a new update while retaining last failure and transfer reports. */
    void beginUpdate() {
        samples.clear();
        forcePass = 0;
    }

    /** Starts a new force sample so stale forces are omitted from the latest capture. */
    void beginForcePass() { forcePass++; }

    /** Retains a material failure and marks its contact pair as measured. */
    void recordFailure(Geometry geometry, MaterialFailure failure) {
        failures.put(failure.bodyId(), failure);
        sample(geometry).hasFailure = true;
    }

    /** Records the latest pair force and adds material and friction energy losses. */
    void recordForce(Geometry geometry, double x, double y, double dampingLoss, double frictionLoss) {
        Sample sample = sample(geometry);
        sample.forcePass = forcePass;
        sample.forceX = x;
        sample.forceY = y;
        sample.dampingLoss += dampingLoss;
        sample.frictionLoss += frictionLoss;
    }

    /** Adds friction energy loss to the pair's current diagnostic sample. */
    void recordFrictionDissipation(Geometry geometry, double frictionLoss) {
        Sample sample = sample(geometry);
        sample.forcePass = forcePass;
        sample.frictionLoss += frictionLoss;
    }

    /** Records a rigid impulse and its losses for both bodies in the contact pair. */
    void recordImpulse(Geometry geometry, double x, double y, double normalLoss, double frictionLoss) {
        Sample sample = sample(geometry);
        sample.hasImpulse = true;
        sample.impulseX += x;
        sample.impulseY += y;
        sample.normalLoss += normalLoss;
        sample.frictionLoss += frictionLoss;
        Pair pair = geometry.pair();
        recordTransfer(pair.a(), pair.b(), -x, -y, normalLoss, frictionLoss);
        recordTransfer(pair.b(), pair.a(), x, y, normalLoss, frictionLoss);
    }

    /** Merges the latest active and recently observed contacts into immutable per-body snapshots. */
    Map<Long, CollisionSnapshot> capture(PhysicsRegistry registry, List<Geometry> active) {
        Map<Long, List<CollisionSnapshot.Contact>> contacts = new HashMap<>();
        var activePairs = new HashSet<Pair>();
        for (Geometry geometry : active) {
            activePairs.add(geometry.pair());
            add(contacts, geometry, samples.get(geometry.pair()), true);
        }
        for (Sample sample : samples.values()) {
            if (!sample.hasMeasurement(forcePass)) {
                continue;
            }
            if (!activePairs.contains(sample.geometry.pair())) {
                add(contacts, sample.geometry, sample, false);
            }
        }

        Map<Long, CollisionSnapshot> results = new HashMap<>();
        for (PhysicalBody body : registry.bodies) {
            Collider collider = body.getCollider();
            if (collider == null) {
                continue;
            }
            long id = body.getID();
            List<CollisionSnapshot.Contact> bodyContacts = contacts.getOrDefault(id, List.of());
            double elastic = 0;
            for (CollisionSnapshot.Contact contact : bodyContacts) {
                if (contact.active()) {
                    double compression = contact.compression();
                    elastic += 0.5 * collider.getMaterial().stiffness() * compression * compression;
                }
            }
            var velocity = body.getVelocity();
            double speed = Math.hypot(velocity.x, velocity.y);
            double omega = body.getAngularVelocity();
            double kinetic = 0.5 * body.getMass() * speed * speed + 0.5 * body.getMomentOfInertia() * omega * omega;
            Optional<MaterialFailure> failure = Optional.ofNullable(failures.get(id));
            Optional<CollisionSnapshot.RigidTransfer> lastTransfer = Optional.empty();
            Transfer transfer = transfers.get(id);
            if (transfer != null) {
                lastTransfer = Optional.of(transfer.snapshot());
            }
            results.put(id, new CollisionSnapshot(collider.getRadius(), collider.getMaterial().maxCompression(), collider.isFailed(), energy(kinetic), energy(elastic), bodyContacts, failure, lastTransfer));
        }
        failures.keySet().retainAll(results.keySet());
        transfers.keySet().retainAll(results.keySet());
        return Map.copyOf(results);
    }

    /** Retains the most recent rigid momentum transfer for one body until the next capture. */
    private void recordTransfer(long body, long other, double x, double y, double normalLoss, double frictionLoss) {
        Transfer last = transfers.get(body);
        if (last == null) {
            last = new Transfer();
            transfers.put(body, last);
        }
        last.other = other;
        last.x = x;
        last.y = y;
        last.normalLoss = normalLoss;
        last.frictionLoss = frictionLoss;
    }

    /** Returns or creates the mutable accumulator associated with one persistent body pair. */
    private Sample sample(Geometry geometry) {
        Pair pair = geometry.pair();
        Sample sample = samples.get(pair);
        if (sample == null) {
            sample = new Sample();
            samples.put(pair, sample);
        }
        sample.geometry = geometry;
        return sample;
    }

    /** Creates mirrored contact observations so each body's normal and force point outward from itself. */
    private void add(Map<Long, List<CollisionSnapshot.Contact>> contacts, Geometry geometry, Sample sample, boolean active) {
        if (sample == null) {
            sample = new Sample();
        }
        double fx = sample.forcePass == forcePass ? sample.forceX : 0;
        double fy = sample.forcePass == forcePass ? sample.forceY : 0;
        double nx = geometry.nx();
        double ny = geometry.ny();
        long a = geometry.pair().a();
        long b = geometry.pair().b();
        add(contacts, a, new CollisionSnapshot.Contact(b, active, new SnapshotVector(geometry.pointAX(), geometry.pointAY()), new SnapshotVector(nx, ny), geometry.compressionA(), geometry.compressionB(), new SnapshotVector(-fx, -fy), new SnapshotVector(-sample.impulseX, -sample.impulseY), energy(sample.dampingLoss), energy(sample.frictionLoss), energy(sample.normalLoss)));
        add(contacts, b, new CollisionSnapshot.Contact(a, active, new SnapshotVector(geometry.pointBX(), geometry.pointBY()), new SnapshotVector(-nx, -ny), geometry.compressionB(), geometry.compressionA(), new SnapshotVector(fx, fy), new SnapshotVector(sample.impulseX, sample.impulseY), energy(sample.dampingLoss), energy(sample.frictionLoss), energy(sample.normalLoss)));
    }

    /** Appends one contact to the owning body's grouped diagnostic list. */
    private static void add(Map<Long, List<CollisionSnapshot.Contact>> contacts, long body, CollisionSnapshot.Contact contact) {
        List<CollisionSnapshot.Contact> list = contacts.get(body);
        if (list == null) {
            list = new ArrayList<>();
            contacts.put(body, list);
        }
        list.add(contact);
    }

    /** Omits non-finite energies and prevents roundoff-sized negative losses from leaking into reports. */
    private static OptionalDouble energy(double value) {
        return Double.isFinite(value) ? OptionalDouble.of(Math.max(0, value)) : OptionalDouble.empty();
    }

    record Pair(long a, long b) { }

    record Geometry(Pair pair, double nx, double ny, double compressionA, double compressionB, double pointAX, double pointAY, double pointBX, double pointBY) { }

    private static final class Transfer {
        private long other;
        private double x;
        private double y;
        private double normalLoss;
        private double frictionLoss;

        CollisionSnapshot.RigidTransfer snapshot() {
            return new CollisionSnapshot.RigidTransfer(other, new SnapshotVector(x, y), energy(normalLoss), energy(frictionLoss));
        }
    }

    private static final class Sample {
        private Geometry geometry;
        private int forcePass = -1;
        private double forceX;
        private double forceY;
        private double impulseX;
        private double impulseY;
        private double dampingLoss;
        private double frictionLoss;
        private double normalLoss;
        private boolean hasImpulse;
        private boolean hasFailure;

        boolean hasMeasurement(int latestForcePass) {
            return forcePass == latestForcePass || hasImpulse || hasFailure || dampingLoss != 0 || frictionLoss != 0;
        }
    }
}
