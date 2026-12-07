package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.IdentityHashMap;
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

    /**
     * Resolves contacts with coincident impact times as one restitution batch. Coupled normal
     * constraints use projected Gauss-Seidel so one pair's impulse does not cause restitution to
     * be repeatedly applied to an adjacent contact at the same instant.
     */
    public List<Result> resolveBatch(PhysicsRegistry registry, List<RigidCollisionDetector.Contact> contacts) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(contacts, "contacts");
        if (contacts.isEmpty()) {
            return List.of();
        }
        if (contacts.size() == 1) {
            return List.of(resolve(registry, contacts.get(0)));
        }

        List<BodyMotion> motions = new ArrayList<>();
        IdentityHashMap<PhysicalBody, BodyMotion> motionByBody = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            BodyMotion motion = new BodyMotion(body, body.getVelocity(), body.getAngularVelocity());
            motions.add(motion);
            motionByBody.put(body, motion);
        }
        List<ImpactRow> rows = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : contacts) {
            PhysicalBody a = Objects.requireNonNull(contact.a(), "contact.a");
            PhysicalBody b = Objects.requireNonNull(contact.b(), "contact.b");
            BodyMotion motionA = motionByBody.get(a);
            BodyMotion motionB = motionByBody.get(b);
            if (a == b || motionA == null || motionB == null) {
                throw new IllegalArgumentException("Every impact pair must contain distinct registered bodies");
            }
            double normalLength = Math.hypot(contact.normalX(), contact.normalY());
            if (!Double.isFinite(normalLength) || normalLength == 0 || !Double.isFinite(contact.pointX()) || !Double.isFinite(contact.pointY())) {
                throw new IllegalArgumentException("Contact normal and point must be finite");
            }
            double nx = contact.normalX() / normalLength;
            double ny = contact.normalY() / normalLength;
            Vec2 positionA = a.getPosition();
            Vec2 positionB = b.getPosition();
            Vec2 armA = new Vec2(contact.pointX() - positionA.x, contact.pointY() - positionA.y);
            Vec2 armB = new Vec2(contact.pointX() - positionB.x, contact.pointY() - positionB.y);
            double speedA = (motionA.velocity().x - motionA.angularVelocity() * armA.y) * nx + (motionA.velocity().y + motionA.angularVelocity() * armA.x) * ny;
            double speedB = (motionB.velocity().x - motionB.angularVelocity() * armB.y) * nx + (motionB.velocity().y + motionB.angularVelocity() * armB.x) * ny;
            double normalSpeed = speedB - speedA;
            Collider colliderA = a.getCollider();
            Collider colliderB = b.getCollider();
            if (colliderA == null || colliderB == null) {
                throw new IllegalArgumentException("Both contact bodies must have colliders");
            }
            double restitution = Math.sqrt(colliderA.getMaterial().restitution() * colliderB.getMaterial().restitution());
            rows.add(new ImpactRow(contact, nx, ny, armA, armB, normalSpeed, restitution));
        }

        solveImpactBatch(rows);
        IdentityHashMap<PhysicalBody, Load> impulses = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            impulses.put(body, new Load());
        }
        for (ImpactRow row : rows) {
            if (row.lambda() > 0) {
                double impulseX = row.lambda() * row.normalX();
                double impulseY = row.lambda() * row.normalY();
                Load loadA = impulses.get(row.contact().a());
                Load loadB = impulses.get(row.contact().b());
                loadA.x -= impulseX;
                loadA.y -= impulseY;
                loadA.torque -= row.armA().x * impulseY - row.armA().y * impulseX;
                loadB.x += impulseX;
                loadB.y += impulseY;
                loadB.torque += row.armB().x * impulseY - row.armB().y * impulseX;
            }
        }
        List<BodyMotion> targets = new ArrayList<>();
        for (BodyMotion motion : motions) {
            Load impulse = impulses.get(motion.body());
            targets.add(new BodyMotion(motion.body(), new Vec2(motion.velocity().x + impulse.x / motion.body().getMass(), motion.velocity().y + impulse.y / motion.body().getMass()), motion.angularVelocity() + impulse.torque / motion.body().getMomentOfInertia()));
        }
        for (BodyMotion target : targets) {
            Load impulse = impulses.get(target.body());
            if (impulse.x != 0 || impulse.y != 0) {
                target.body().applyImpulse(new Vec2(impulse.x, impulse.y), new Vec2(0, 0));
            }
        }
        commitParentFirst(targets);

        List<Result> results = new ArrayList<>();
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            ImpactRow row = rows.get(rowIndex);
            double normalSpeedAfter = row.normalSpeed();
            for (ImpactRow other : rows) {
                normalSpeedAfter += effectiveInverseMass(row, other) * other.lambda();
            }
            results.add(new Result(row.lambda() > 0, row.lambda(), row.normalSpeed(), normalSpeedAfter));
        }
        return List.copyOf(results);
    }

    /** Solves coupled restitution targets for all contacts in one simultaneous batch. */
    private static void solveImpactBatch(List<ImpactRow> rows) {
        for (int iteration = 0; iteration < 64; iteration++) {
            for (ImpactRow row : rows) {
                double diagonal = effectiveInverseMass(row, row);
                double residual = (1 + row.restitution()) * row.normalSpeed();
                for (ImpactRow other : rows) {
                    residual += effectiveInverseMass(row, other) * other.lambda();
                }
                row.setLambda(Math.max(0, row.lambda() - residual / diagonal));
            }
            if (maximumImpactViolation(rows) <= 1e-12) {
                return;
            }
        }
        if (maximumImpactViolation(rows) > 1e-10) {
            throw new IllegalStateException("Simultaneous rigid impact constraints did not converge");
        }
    }

    /** Measures complementarity error for the coupled restitution constraints. */
    private static double maximumImpactViolation(List<ImpactRow> rows) {
        double maximum = 0;
        for (ImpactRow row : rows) {
            double residual = (1 + row.restitution()) * row.normalSpeed();
            for (ImpactRow other : rows) {
                residual += effectiveInverseMass(row, other) * other.lambda();
            }
            double violation = row.lambda() > 0 ? Math.abs(residual) : Math.max(0, -residual);
            maximum = Math.max(maximum, violation);
        }
        return maximum;
    }

    /** Returns the shared translational and rotational inverse mass for two impact constraints. */
    private static double effectiveInverseMass(ImpactRow first, ImpactRow second) {
        double sum = 0;
        sum += impactContribution(first, second, first.contact().a());
        sum += impactContribution(first, second, first.contact().b());
        return sum;
    }

    /** Adds the common body's inverse mass and inertia contribution. */
    private static double impactContribution(ImpactRow first, ImpactRow second, PhysicalBody body) {
        double firstSign = impactSign(first, body);
        double secondSign = impactSign(second, body);
        if (firstSign == 0 || secondSign == 0) {
            return 0;
        }
        double normalDot = first.normalX() * second.normalX() + first.normalY() * second.normalY();
        double firstMoment = first.arm(body).x * first.normalY() - first.arm(body).y * first.normalX();
        double secondMoment = second.arm(body).x * second.normalY() - second.arm(body).y * second.normalX();
        return firstSign * secondSign * (normalDot / body.getMass() + firstMoment * secondMoment / body.getMomentOfInertia());
    }

    /** Returns a contact body's generalized sign, or zero if it does not participate. */
    private static double impactSign(ImpactRow row, PhysicalBody body) {
        if (row.contact().a() == body) {
            return -1;
        }
        if (row.contact().b() == body) {
            return 1;
        }
        return 0;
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

    private static final class Load {
        private double x;
        private double y;
        private double torque;
    }

    private static final class ImpactRow {
        private final RigidCollisionDetector.Contact contact;
        private final double normalX;
        private final double normalY;
        private final Vec2 armA;
        private final Vec2 armB;
        private final double normalSpeed;
        private final double restitution;
        private double lambda;

        private ImpactRow(RigidCollisionDetector.Contact contact, double normalX, double normalY, Vec2 armA, Vec2 armB, double normalSpeed, double restitution) {
            this.contact = contact;
            this.normalX = normalX;
            this.normalY = normalY;
            this.armA = armA;
            this.armB = armB;
            this.normalSpeed = normalSpeed;
            this.restitution = restitution;
        }

        private RigidCollisionDetector.Contact contact() { return contact; }
        private double normalX() { return normalX; }
        private double normalY() { return normalY; }
        private Vec2 armA() { return armA; }
        private Vec2 armB() { return armB; }
        private Vec2 arm(PhysicalBody body) { return body == contact.a() ? armA : armB; }
        private double normalSpeed() { return normalSpeed; }
        private double restitution() { return restitution; }
        private double lambda() { return lambda; }
        private void setLambda(double lambda) { this.lambda = lambda; }
    }
}
