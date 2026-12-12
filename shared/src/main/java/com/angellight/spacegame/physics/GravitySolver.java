package com.angellight.spacegame.physics;

import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Calculates equal and opposite pairwise gravity for the registered physical bodies. */
public final class GravitySolver {
    private final Registry<PhysicalBody> bodies;
    private final IdentityRegistry identities;
    private final Vec2 pairForce = new Vec2(0, 0);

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
        ReferenceFrameTransform.State stateA = ReferenceFrameTransform.capture(a, identities);
        ReferenceFrameTransform.State stateB = ReferenceFrameTransform.capture(b, identities);
        Vec2 positionA = centerOfMassPosition(a, stateA);
        Vec2 positionB = centerOfMassPosition(b, stateB);
        if (!calculateForce(a.getGravitationalMass(), b.getGravitationalMass(), positionB.x - positionA.x, positionB.y - positionA.y, pairForce)) {
            return;
        }
        applyWorldForce(a, pairForce);
        applyWorldForce(b, new Vec2(-pairForce.x, -pairForce.y));
    }

    private void applyWorldForce(PhysicalBody body, Vec2 force) {
        List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(body, identities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        Vec2 localForce = ReferenceFrameTransform.transformDirection(root, body, force, identities);
        body.applyForce(localForce);
    }

    private static Vec2 centerOfMassPosition(PhysicalBody body, ReferenceFrameTransform.State state) {
        Angle2D orientation = new Angle2D(state.orientation());
        Vec2 localOffset = body.getCenterOfMass();
        double offsetX = orientation.rotateX(localOffset.x, localOffset.y);
        double offsetY = orientation.rotateY(localOffset.x, localOffset.y);
        return new Vec2(state.origin().x + offsetX, state.origin().y + offsetY);
    }

    /** Writes the force on A due to B; returns false for zero-mass or coincident pairs. */
    public static boolean calculateForce(double massA, double massB, double dx, double dy, Vec2 output) {
        output.x = 0;
        output.y = 0;
        if (massA == 0 || massB == 0) {
            return false;
        }
        if (!Double.isFinite(massA) || !Double.isFinite(massB)) {
            throw new IllegalStateException("Gravitational masses must be finite");
        }
        double distance = Math.hypot(dx, dy);
        if (distance == 0) {
            return false;
        }
        double magnitude = Constants.GravitationalConstant * massA * massB / (distance * distance);
        double largest = Math.max(Math.abs(dx), Math.abs(dy));
        double x = dx / largest;
        double y = dy / largest;
        double length = Math.hypot(x, y);
        output.x = (x / length) * magnitude;
        output.y = (y / length) * magnitude;
        return true;
    }
}
