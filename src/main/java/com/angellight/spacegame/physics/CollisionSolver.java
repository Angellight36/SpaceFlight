package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.math.Vec2;

/** Resolves translation-only circle contacts over the existing physical registry, without entity-specific rules. */
public final class CollisionSolver {
    private static final int ITERATIONS = 8;
    private final PhysicsRegistry physicsRegistry;

    public CollisionSolver(PhysicsRegistry physicsRegistry) {
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry cannot be null");
    }

    /**
     * Separates overlaps using inverse inertial mass and applies equal/opposite
     * inelastic normal and friction impulses. Position correction never adds
     * velocity. Call after velocity integration to support resting contact before
     * movement, and again after position integration to catch new overlaps.
     * Bodies without colliders do not participate. No angular state is changed.
     */
    public void resolve() {
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            boolean changed = false;
            for (int i = 0; i < physicsRegistry.bodies.size(); i++) {
                PhysicalBody a = physicsRegistry.bodies.get(i);
                if (a.getCollider() == null) {
                    continue;
                }
                for (int j = i + 1; j < physicsRegistry.bodies.size(); j++) {
                    PhysicalBody b = physicsRegistry.bodies.get(j);
                    if (b.getCollider() != null) {
                        if (resolvePair(a, b)) {
                            changed = true;
                        }
                    }
                }
            }
            if (!changed) {
                break;
            }
        }
    }

    private boolean resolvePair(PhysicalBody a, PhysicalBody b) {
        CircleCollider colliderA = a.getCollider();
        CircleCollider colliderB = b.getCollider();
        Vec2 positionA = a.getPositionRef();
        Vec2 positionB = b.getPositionRef();
        double dx = positionB.x - positionA.x;
        double dy = positionB.y - positionA.y;
        double distance = Math.hypot(dx, dy);
        double radius = colliderA.getRadius() + colliderB.getRadius();
        if (!Double.isFinite(radius)) {
            throw new IllegalStateException("Combined collision radius must be finite");
        }
        double coordinateUlp = Math.max(Math.max(Math.ulp(positionA.x), Math.ulp(positionA.y)), Math.max(Math.ulp(positionB.x), Math.ulp(positionB.y)));
        double tolerance = Math.max(1e-9, 2 * Math.max(coordinateUlp, Math.ulp(radius)));
        if (distance > radius + tolerance) {
            return false;
        }

        // Coincident centers have no geometric normal; choose a deterministic axis.
        double normalX = distance > 0 ? dx / distance : 1;
        double normalY = distance > 0 ? dy / distance : 0;
        double inverseMassA = 1 / a.getMass();
        double inverseMassB = 1 / b.getMass();
        double inverseMass = inverseMassA + inverseMassB;
        double penetration = radius - distance;
        if (penetration > 0) {
            double correctionA = penetration * (inverseMassA / inverseMass);
            double correctionB = penetration * (inverseMassB / inverseMass);
            positionA.x -= normalX * correctionA;
            positionA.y -= normalY * correctionA;
            positionB.x += normalX * correctionB;
            positionB.y += normalY * correctionB;
        }

        Vec2 velocityA = a.getVelocityRef();
        Vec2 velocityB = b.getVelocityRef();
        double relativeX = velocityB.x - velocityA.x;
        double relativeY = velocityB.y - velocityA.y;
        double normalVelocity = relativeX * normalX + relativeY * normalY;
        if (normalVelocity >= 0) {
            return penetration > 0;
        }

        // Restitution is fixed at zero: remove closing speed without adding bounce.
        double normalImpulse = -normalVelocity / inverseMass;
        applyImpulse(velocityA, velocityB, normalX * normalImpulse, normalY * normalImpulse, inverseMassA, inverseMassB);

        double tangentX = -normalY;
        double tangentY = normalX;
        double tangentVelocity = (velocityB.x - velocityA.x) * tangentX + (velocityB.y - velocityA.y) * tangentY;
        double frictionImpulse = -tangentVelocity / inverseMass;
        double staticFriction = Math.sqrt(colliderA.getStaticFriction()) * Math.sqrt(colliderB.getStaticFriction());
        if (Math.abs(frictionImpulse) > staticFriction * normalImpulse) {
            double kineticFriction = Math.sqrt(colliderA.getKineticFriction()) * Math.sqrt(colliderB.getKineticFriction());
            double magnitude = Math.min(Math.abs(frictionImpulse), kineticFriction * normalImpulse);
            frictionImpulse = Math.copySign(magnitude, frictionImpulse);
        }
        applyImpulse(velocityA, velocityB, tangentX * frictionImpulse, tangentY * frictionImpulse, inverseMassA, inverseMassB);
        return true;
    }

    private void applyImpulse(Vec2 velocityA, Vec2 velocityB, double impulseX, double impulseY, double inverseMassA, double inverseMassB) {
        velocityA.x -= impulseX * inverseMassA;
        velocityA.y -= impulseY * inverseMassA;
        velocityB.x += impulseX * inverseMassB;
        velocityB.y += impulseY * inverseMassB;
    }
}
