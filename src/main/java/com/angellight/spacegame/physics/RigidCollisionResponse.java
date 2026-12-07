package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.math.Vec2;

/** Applies a single frictionless normal impulse to a swept rigid-body contact. */
public final class RigidCollisionResponse {
    private static final double NORMAL_SPEED_TOLERANCE = 1e-9;

    /** Result of checking a contact; impulse magnitude is measured in newton seconds. */
    public record Result(boolean applied, double impulseMagnitude, double normalSpeedBefore, double normalSpeedAfter) { }

    /**
     * Applies an equal and opposite impulse when the contact points are closing. Linear and
     * angular velocities are interpreted in universe axes. Per-body restitution combines as
     * the geometric mean; prepared forces and torques are left untouched.
     *
     * <p>The registry is used to re-express every registered body's world velocity after a
     * parent-frame impulse. This prevents a parent's instantaneous frame change from becoming
     * an unintended velocity impulse on its children.</p>
     *
     * @throws IllegalArgumentException if either contact body is not registered or the contact
     *         data is non-finite
     */
    public Result resolve(PhysicsRegistry registry, RigidCollisionDetector.Contact contact) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(contact, "contact");
        PhysicalBody a = Objects.requireNonNull(contact.a(), "contact.a");
        PhysicalBody b = Objects.requireNonNull(contact.b(), "contact.b");
        if (a == b) {
            throw new IllegalArgumentException("A body cannot collide with itself");
        }

        double normalLength = Math.hypot(contact.normalX(), contact.normalY());
        if (!Double.isFinite(normalLength) || normalLength == 0 || !Double.isFinite(contact.pointX()) || !Double.isFinite(contact.pointY())) {
            throw new IllegalArgumentException("Contact normal and point must be finite");
        }
        double nx = contact.normalX() / normalLength;
        double ny = contact.normalY() / normalLength;

        List<BodyMotion> motions = new ArrayList<>();
        BodyMotion motionA = null;
        BodyMotion motionB = null;
        for (PhysicalBody body : registry.bodies) {
            BodyMotion motion = new BodyMotion(body, body.getVelocity(), body.getAngularVelocity());
            motions.add(motion);
            if (body == a) {
                motionA = motion;
            } else if (body == b) {
                motionB = motion;
            }
        }
        if (motionA == null || motionB == null) {
            throw new IllegalArgumentException("Both contact bodies must be registered");
        }

        Vec2 positionA = a.getPosition();
        Vec2 positionB = b.getPosition();
        Vec2 armA = new Vec2(contact.pointX() - positionA.x, contact.pointY() - positionA.y);
        Vec2 armB = new Vec2(contact.pointX() - positionB.x, contact.pointY() - positionB.y);
        double pointVelocityAX = motionA.velocity().x - motionA.angularVelocity() * armA.y;
        double pointVelocityAY = motionA.velocity().y + motionA.angularVelocity() * armA.x;
        double pointVelocityBX = motionB.velocity().x - motionB.angularVelocity() * armB.y;
        double pointVelocityBY = motionB.velocity().y + motionB.angularVelocity() * armB.x;
        double normalSpeed = (pointVelocityBX - pointVelocityAX) * nx + (pointVelocityBY - pointVelocityAY) * ny;
        if (!Double.isFinite(normalSpeed)) {
            throw new IllegalArgumentException("Contact point velocity must be finite");
        }
        if (normalSpeed >= -NORMAL_SPEED_TOLERANCE) {
            return new Result(false, 0, normalSpeed, normalSpeed);
        }

        Collider colliderA = a.getCollider();
        Collider colliderB = b.getCollider();
        if (colliderA == null || colliderB == null) {
            throw new IllegalArgumentException("Both contact bodies must have colliders");
        }
        double inverseMassA = 1 / a.getMass();
        double inverseMassB = 1 / b.getMass();
        double armNormalA = armA.x * ny - armA.y * nx;
        double armNormalB = armB.x * ny - armB.y * nx;
        double inverseInertiaA = 1 / a.getMomentOfInertia();
        double inverseInertiaB = 1 / b.getMomentOfInertia();
        double effectiveInverseMass = inverseMassA + inverseMassB + armNormalA * armNormalA * inverseInertiaA + armNormalB * armNormalB * inverseInertiaB;
        if (!Double.isFinite(effectiveInverseMass) || effectiveInverseMass <= 0) {
            throw new IllegalStateException("Contact effective mass is not finite and positive");
        }
        double restitution = Math.sqrt(colliderA.getMaterial().restitution() * colliderB.getMaterial().restitution());
        double impulseMagnitude = -(1 + restitution) * normalSpeed / effectiveInverseMass;
        if (!Double.isFinite(impulseMagnitude) || impulseMagnitude < 0) {
            throw new IllegalStateException("Contact impulse is outside the finite numeric range");
        }
        if (impulseMagnitude == 0) {
            return new Result(false, 0, normalSpeed, normalSpeed);
        }

        double impulseX = impulseMagnitude * nx;
        double impulseY = impulseMagnitude * ny;
        a.applyImpulse(new Vec2(-impulseX, -impulseY), armA);
        b.applyImpulse(new Vec2(impulseX, impulseY), armB);

        Vec2 targetVelocityA = new Vec2(motionA.velocity().x - impulseX * inverseMassA, motionA.velocity().y - impulseY * inverseMassA);
        Vec2 targetVelocityB = new Vec2(motionB.velocity().x + impulseX * inverseMassB, motionB.velocity().y + impulseY * inverseMassB);
        double targetAngularVelocityA = motionA.angularVelocity() - (armA.x * impulseY - armA.y * impulseX) * inverseInertiaA;
        double targetAngularVelocityB = motionB.angularVelocity() + (armB.x * impulseY - armB.y * impulseX) * inverseInertiaB;
        for (int i = 0; i < motions.size(); i++) {
            BodyMotion motion = motions.get(i);
            if (motion.body() == a) {
                motions.set(i, new BodyMotion(a, targetVelocityA, targetAngularVelocityA));
            } else if (motion.body() == b) {
                motions.set(i, new BodyMotion(b, targetVelocityB, targetAngularVelocityB));
            }
        }
        commitParentFirst(motions);
        return new Result(true, impulseMagnitude, normalSpeed, -restitution * normalSpeed);
    }

    /** Re-expresses captured inertial velocities in parent-first order after frame motion changes. */
    private static void commitParentFirst(List<BodyMotion> motions) {
        for (int i = 1; i < motions.size(); i++) {
            BodyMotion value = motions.get(i);
            int depth = value.body().getCoordinateFrame().getDepth();
            int j = i - 1;
            while (j >= 0 && motions.get(j).body().getCoordinateFrame().getDepth() > depth) {
                motions.set(j + 1, motions.get(j));
                j--;
            }
            motions.set(j + 1, value);
        }
        for (BodyMotion motion : motions) {
            motion.body().setVelocity(motion.velocity());
            motion.body().setAngularVelocity(motion.angularVelocity());
        }
    }

    /** Frozen world-axis translational and angular velocity at one impact instant. */
    private record BodyMotion(PhysicalBody body, Vec2 velocity, double angularVelocity) { }
}
