package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;

/** Prepares pairwise gravity for all registered physical bodies, independently of their owning entities. */
public final class GravitySolver {
    private final PhysicsRegistry physicsRegistry;

    /** Observes the existing registry; no bodies are copied or registered by this solver. */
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
        double massA = a.getGravitationalMass();
        double massB = b.getGravitationalMass();
        if (massA == 0 || massB == 0) {
            return;
        }
        if (!Double.isFinite(massA) || !Double.isFinite(massB)) {
            throw new IllegalStateException("Gravitational masses must be finite");
        }
        Vec2 displacement = VectorMath.subtract(b.getPositionRef(), a.getPositionRef());
        double distance = VectorMath.length(displacement);
        if (distance == 0) {
            return;
        }

        double magnitude = Constants.GravitationalConstant * massA * massB / (distance * distance);
        Vec2 direction = VectorMath.normalize(displacement);
        Vec2 force = VectorMath.scale(direction, magnitude);
        a.addForce(force.x, force.y);
        b.addForce(-force.x, -force.y);
    }
}
