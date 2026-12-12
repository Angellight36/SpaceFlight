package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.math.Vec2;

/** Prepares pairwise gravity for all registered physical bodies, independently of their owning entities. */
public final class GravitySolver {
    private final PhysicsRegistry physicsRegistry;
    private final Vec2 pairForce = new Vec2(0, 0);

    /**
     * Observes the existing registry; no bodies are copied or registered by this solver.
     *
     * @param physicsRegistry registry of physical bodies in the current simulation
     */
    public GravitySolver(PhysicsRegistry physicsRegistry) {
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry cannot be null");
    }

    /**
     * Adds equal and opposite forces once per unordered pair, using gravitational
     * mass. Call once per physics substep before integration; existing forces
     * remain accumulated. Zero-mass and coincident pairs are skipped.
     */
    public void updateForces() {
        for (int i = 0; i < physicsRegistry.bodies.size(); i++) {
            PhysicalBody a = physicsRegistry.bodies.get(i);
            for (int j = i + 1; j < physicsRegistry.bodies.size(); j++) {
                PhysicalBody b = physicsRegistry.bodies.get(j);
                applyGravity(a, b);
            }
        }
    }

    private void applyGravity(PhysicalBody a, PhysicalBody b) {
        Vec2 positionA = a.getPosition();
        Vec2 positionB = b.getPosition();
        if (calculateForce(a.getGravitationalMass(), b.getGravitationalMass(), positionB.x - positionA.x, positionB.y - positionA.y, pairForce)) {
            a.addForce(pairForce.x, pairForce.y);
            b.addForce(-pairForce.x, -pairForce.y);
        }
    }

    /**
     * Writes the force on A due to B, using gravitational masses and B-minus-A
     * displacement in SI units. Shared by integration and snapshot diagnostics.
     * Returns false and writes zero for zero-mass or coincident pairs. There is
     * no distance cutoff or softening. The caller owns the output vector.
     *
     * @param massA gravitational mass of the receiving body in kg
     * @param massB gravitational mass of the attracting body in kg
     * @param dx x displacement from A to B in meters
     * @param dy y displacement from A to B in meters
     * @param output caller-owned vector overwritten with the force on A in newtons
     * @return {@code true} when the pair is evaluated, or {@code false} for zero-mass or coincident pairs
     * @throws IllegalStateException if a nonzero-mass pair contains a nonfinite gravitational mass
     */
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
        // Keep the same operation order as VectorMath.normalize followed by scale.
        double largest = Math.max(Math.abs(dx), Math.abs(dy));
        double x = dx / largest;
        double y = dy / largest;
        double length = Math.hypot(x, y);
        output.x = (x / length) * magnitude;
        output.y = (y / length) * magnitude;
        return true;
    }
}
