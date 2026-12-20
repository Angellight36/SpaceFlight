package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Vec3;

/** Calculates equal and opposite pairwise gravity for the registered physical bodies. */
public final class GravitySolver {
    private final Registry<PhysicalBody> bodies;
    private final IdentityRegistry identities;
    private final SpatialTransform pairTransform = new SpatialTransform();
    private final Vec3 pairForce = new Vec3(0, 0);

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
