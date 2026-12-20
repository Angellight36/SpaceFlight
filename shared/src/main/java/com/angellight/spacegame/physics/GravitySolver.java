package com.angellight.spacegame.physics;

import java.util.IdentityHashMap;
import java.util.Objects;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Calculates equal and opposite pairwise gravity for the registered physical bodies. */
public final class GravitySolver {
    private final Registry<PhysicalBody> bodies;
    private final IdentityRegistry identities;
    private final SpatialTransform pairTransform = new SpatialTransform();
    private final Vec3 pairForce = new Vec3(0, 0, 0);
    private final Vec3 pointA = new Vec3(0, 0, 0), pointB = new Vec3(0, 0, 0), acceleration = new Vec3(0, 0, 0);
    private final Quaternion rotation = new Quaternion();
    private final Vec3 previous = new Vec3(0, 0, 0), current = new Vec3(0, 0, 0), velocity = new Vec3(0, 0, 0);
    private final IdentityHashMap<PhysicalBody, Vec3> startGravity = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, Vec3> endGravity = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, Vec3> absoluteGravity = new IdentityHashMap<>();

    public GravitySolver(Registry<PhysicalBody> bodies, IdentityRegistry identities) {
        this.bodies = Objects.requireNonNull(bodies, "bodies");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /** Adds gravity once per unordered pair while preserving already accumulated forces. */
    public void updateForces() {
        for (int first = 0; first < bodies.size(); first++) {
            PhysicalBody a = bodies.get(first);
            for (int second = first + 1; second < bodies.size(); second++) {
                applyGravity(a, bodies.get(second));
            }
        }
    }

    /** Captures gravitational acceleration in each celestial body's parent axes before motion. */
    public void captureCelestialAccelerations(Iterable<? extends PhysicalBody> celestial) {
        captureAccelerations(celestial, startGravity);
    }

    /**
     * Completes the gravity velocity kick after positions have advanced. Parent acceleration is
     * subtracted so child bodies retain parent-relative coordinates.
     */
    public void correctCelestialVelocities(Iterable<? extends PhysicalBody> celestial, double seconds) {
        captureAccelerations(celestial, endGravity);
        for (PhysicalBody body : celestial) {
            Vec3 before = startGravity.get(body);
            Vec3 after = endGravity.get(body);
            if (before == null || after == null) throw new IllegalStateException("Missing gravity integration capture");
            VectorMath.subtract(after, before, current);
            body.getVelocity(velocity);
            velocity.set(velocity.x + 0.5 * seconds * current.x, velocity.y + 0.5 * seconds * current.y, velocity.z + 0.5 * seconds * current.z);
            body.setVelocity(velocity);
        }
    }

    private void captureAccelerations(Iterable<? extends PhysicalBody> celestial, IdentityHashMap<PhysicalBody, Vec3> output) {
        for (PhysicalBody body : celestial) {
            Vec3 total = absoluteGravity.get(body);
            if (total == null) {
                total = new Vec3(0, 0, 0);
                absoluteGravity.put(body, total);
            } else total.set(0, 0, 0);
            body.getCenterOfMass(pointA);
            for (int index = 0; index < bodies.size(); index++) {
                PhysicalBody other = bodies.get(index);
                if (other == body) continue;
                other.getCenterOfMass(pointB);
                ReferenceFrameTransform.resolveSpatial(other, body, identities, pairTransform);
                pairTransform.transformPosition(pointB, pointB);
                if (calculateForce(body.getGravitationalMass(), other.getGravitationalMass(), pointB.x - pointA.x, pointB.y - pointA.y, pointB.z - pointA.z, pairForce)) {
                    VectorMath.add(total, pairForce, total);
                }
            }
            body.getOrientation(rotation);
            rotation.rotate(total, acceleration);
            VectorMath.scale(acceleration, 1 / body.getMass(), total);
        }
        for (PhysicalBody body : celestial) {
            Vec3 relative = output.get(body);
            if (relative == null) {
                relative = new Vec3(0, 0, 0);
                output.put(body, relative);
            }
            relative.set(absoluteGravity.get(body));
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            if (parent instanceof PhysicalBody parentBody) {
                Vec3 parentGravity = absoluteGravity.get(parentBody);
                if (parentGravity != null) {
                    parentBody.getOrientation(rotation);
                    rotation.inverseRotate(parentGravity, previous);
                    VectorMath.subtract(relative, previous, relative);
                }
            }
        }
    }

    private void applyGravity(PhysicalBody a, PhysicalBody b) {
        ReferenceFrameTransform.resolveSpatial(b, a, identities, pairTransform);
        Vec3 positionA = a.getCenterOfMass();
        Vec3 positionB = b.getCenterOfMass();
        pairTransform.transformPosition(positionB, positionB);
        if (!calculateForce(a.getGravitationalMass(), b.getGravitationalMass(), positionB.x - positionA.x, positionB.y - positionA.y, positionB.z - positionA.z, pairForce)) {
            return;
        }
        a.applyForce(pairForce);
        pairForce.x = -pairForce.x;
        pairForce.y = -pairForce.y;
        pairForce.z = -pairForce.z;
        pairTransform.inverseTransformDirection(pairForce, pairForce);
        b.applyForce(pairForce);
    }

    /** Writes the force on A due to B; returns false for zero-mass or coincident pairs. */
    public static boolean calculateForce(double massA, double massB, double dx, double dy, double dz, Vec3 output) {
        output.x = 0;
        output.y = 0;
        output.z = 0;
        if (massA == 0 || massB == 0) {
            return false;
        }
        if (!Double.isFinite(massA) || !Double.isFinite(massB)) {
            throw new IllegalStateException("Gravitational masses must be finite");
        }
        double distance = Math.hypot(Math.hypot(dx, dy), dz);
        if (distance == 0) {
            return false;
        }
        double magnitude = Constants.GravitationalConstant * massA * massB / (distance * distance);
        double largest = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        double x = dx / largest;
        double y = dy / largest;
        double z = dz / largest;
        double length = Math.hypot(Math.hypot(x, y), z);
        output.x = (x / length) * magnitude;
        output.y = (y / length) * magnitude;
        output.z = (z / length) * magnitude;
        return true;
    }
}
