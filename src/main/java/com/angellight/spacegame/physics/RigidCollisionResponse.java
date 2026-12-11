package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.math.Vec2;

/** Applies restitution and Coulomb tangential impulses to swept rigid-body contacts. */
public final class RigidCollisionResponse {
    private static final double NORMAL_SPEED_TOLERANCE = 1e-9;
    private static final double FRICTION_CAPTURE_SPEED = 0.05;
    private static final double IMPACT_SOLVE_TOLERANCE = 1e-10;

    /**
     * Result of checking a contact; impulse magnitude is measured in newton seconds.
     *
     * @param applied whether the response applied a positive normal impulse
     * @param impulseMagnitude resolved normal impulse magnitude in N·s
     * @param tangentialImpulseMagnitude resolved friction impulse magnitude in N·s
     * @param normalSpeedBefore signed relative speed along the normal before the response, in m/s
     * @param tangentialSpeedBefore signed relative speed along the tangent before the response, in m/s
     * @param normalSpeedAfter signed relative speed along the normal after applying the batch, in m/s
     * @param normalEffectiveMassKilograms effective contact mass along the normal in kg, including rotational
     *     inertia
     */
    public record Result(boolean applied, double impulseMagnitude, double tangentialImpulseMagnitude, double normalSpeedBefore, double tangentialSpeedBefore, double normalSpeedAfter, double normalEffectiveMassKilograms) { }

    /**
     * Applies equal and opposite normal and tangential impulses when the contact points are
     * closing. Linear and angular velocities are interpreted in universe axes. Restitution and
     * friction coefficients combine as geometric means; prepared forces and torques are untouched.
     *
     * <p>The registry is used to re-express every registered body's world velocity after a
     * parent-frame impulse. This prevents a parent's instantaneous frame change from becoming
     * an unintended velocity impulse on its children.</p>
     *
     * @param registry physics registry containing the bodies taking part in the response
     * @param contact contact whose impulse should be solved and applied
     * @return result containing the contact speeds and both resolved impulse magnitudes
     * @throws IllegalArgumentException if either contact body is not registered or the contact
     *         data is non-finite
     */
    public Result resolve(PhysicsRegistry registry, RigidCollisionDetector.Contact contact) {
        Objects.requireNonNull(contact, "contact");
        return resolveBatch(registry, List.of(contact)).get(0);
    }

    /**
     * Resolves contacts with coincident impact times as one restitution batch. Coupled normal
     * constraints use projected Gauss-Seidel so one pair's impulse does not cause restitution to
     * be repeatedly applied to an adjacent contact at the same instant.
     *
     * @param registry physics registry containing the bodies taking part in the response
     * @param contacts contacts at the same event time, in the result order expected by the caller
     * @return one result per input contact in the same order, including contacts with zero applied impulse
     * @throws IllegalArgumentException if a pair is invalid, its body or collider is absent, or its contact
     *     geometry is invalid
     * @throws IllegalStateException if the coupled impact friction constraints do not converge
     */
    public List<Result> resolveBatch(PhysicsRegistry registry, List<RigidCollisionDetector.Contact> contacts) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(contacts, "contacts");
        if (contacts.isEmpty()) {
            return List.of();
        }
        List<BodyMotion> motions = new ArrayList<>();
        IdentityHashMap<PhysicalBody, BodyMotion> motionByBody = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            BodyMotion motion = new BodyMotion(body, body.getVelocity(), body.getAngularVelocity());
            motions.add(motion);
            motionByBody.put(body, motion);
        }
        List<ImpactRow> rows = new ArrayList<>();
        List<ImpactConstraint> constraints = new ArrayList<>();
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
            double tangentX = -ny;
            double tangentY = nx;
            double tangentSpeedA = (motionA.velocity().x - motionA.angularVelocity() * armA.y) * tangentX + (motionA.velocity().y + motionA.angularVelocity() * armA.x) * tangentY;
            double tangentSpeedB = (motionB.velocity().x - motionB.angularVelocity() * armB.y) * tangentX + (motionB.velocity().y + motionB.angularVelocity() * armB.x) * tangentY;
            double tangentSpeed = tangentSpeedB - tangentSpeedA;
            Collider colliderA = a.getCollider();
            Collider colliderB = b.getCollider();
            if (colliderA == null || colliderB == null) {
                throw new IllegalArgumentException("Both contact bodies must have colliders");
            }
        double restitution = Math.sqrt(colliderA.getRestitution() * colliderB.getRestitution());
            double staticFriction = combineFriction(colliderA.getStaticFriction(), colliderB.getStaticFriction());
            double kineticFriction = combineFriction(colliderA.getKineticFriction(), colliderB.getKineticFriction());
            ImpactRow row = new ImpactRow(contact, armA, armB, normalSpeed, tangentSpeed);
            double impactSpeed = normalSpeed < -NORMAL_SPEED_TOLERANCE ? normalSpeed : 0;
            ImpactConstraint normal = new ImpactConstraint(row, nx, ny, (1 + restitution) * impactSpeed, true, staticFriction, kineticFriction, 0);
            row.setNormalConstraint(normal);
            constraints.add(normal);
            if (staticFriction > 0 || kineticFriction > 0) {
                double direction = Math.abs(tangentSpeed) > FRICTION_CAPTURE_SPEED ? Math.signum(tangentSpeed) : 0;
                ImpactConstraint tangent = new ImpactConstraint(row, tangentX, tangentY, tangentSpeed, false, staticFriction, kineticFriction, direction);
                tangent.setNormalPartner(normal);
                normal.setTangentPartner(tangent);
                row.setTangentConstraint(tangent);
                constraints.add(tangent);
            }
            rows.add(row);
        }

        solveImpactBatch(constraints);
        IdentityHashMap<PhysicalBody, Load> impulses = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            impulses.put(body, new Load());
        }
        for (ImpactConstraint constraint : constraints) {
            if (constraint.lambda() != 0) {
                double impulseX = constraint.lambda() * constraint.axisX();
                double impulseY = constraint.lambda() * constraint.axisY();
                ImpactRow row = constraint.row();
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
            ImpactConstraint normal = row.normalConstraint();
            for (ImpactConstraint other : constraints) {
                normalSpeedAfter += effectiveInverseMass(normal, other) * other.lambda();
            }
            double tangentialImpulse = row.tangentConstraint() == null ? 0 : Math.abs(row.tangentConstraint().lambda());
            double normalEffectiveMass = 1 / effectiveInverseMass(normal, normal);
            results.add(new Result(normal.lambda() > 0, normal.lambda(), tangentialImpulse, row.normalSpeed(), row.tangentialSpeed(), normalSpeedAfter, normalEffectiveMass));
        }
        return List.copyOf(results);
    }

    /** Solves coupled normal restitution and bounded tangential impulses for simultaneous contacts. */
    private static void solveImpactBatch(List<ImpactConstraint> constraints) {
        double[][] matrix = impactInverseMassMatrix(constraints);
        for (int iteration = 0; iteration < 128; iteration++) {
            for (int rowIndex = 0; rowIndex < constraints.size(); rowIndex++) {
                ImpactConstraint row = constraints.get(rowIndex);
                if (!row.isNormal() && row.isKinetic()) {
                    updateKineticImpulse(row);
                    continue;
                }
                double residual = impactResidual(rowIndex, constraints, matrix);
                double next = row.lambda() - residual / matrix[rowIndex][rowIndex];
                if (row.isNormal()) {
                    row.setLambda(Math.max(0, next));
                    if (row.tangentPartner() != null) {
                        updateTangentImpulse(row.tangentPartner());
                    }
                } else {
                    double bound = row.staticCoefficient() * row.normalPartner().lambda();
                    row.setLambda(Math.max(-bound, Math.min(bound, next)));
                }
            }
            transitionImpactFriction(constraints, matrix);
            if (maximumImpactViolation(constraints, matrix) <= IMPACT_SOLVE_TOLERANCE) {
                return;
            }
        }
        if (maximumImpactViolation(constraints, matrix) > IMPACT_SOLVE_TOLERANCE * 8) {
            throw new IllegalStateException("Simultaneous rigid impact friction constraints did not converge");
        }
    }

    /** Measures the current velocity residual for one normal or tangent impulse row. */
    private static double impactResidual(int rowIndex, List<ImpactConstraint> constraints, double[][] matrix) {
        ImpactConstraint row = constraints.get(rowIndex);
        double residual = row.baseValue();
        for (int otherIndex = 0; otherIndex < constraints.size(); otherIndex++) {
            residual += matrix[rowIndex][otherIndex] * constraints.get(otherIndex).lambda();
        }
        return residual;
    }

    /** Measures normal complementarity and sticking friction error while allowing sliding at a limit. */
    private static double maximumImpactViolation(List<ImpactConstraint> constraints, double[][] matrix) {
        double maximum = 0;
        for (int rowIndex = 0; rowIndex < constraints.size(); rowIndex++) {
            ImpactConstraint row = constraints.get(rowIndex);
            if (!row.isNormal() && row.isKinetic()) {
                continue;
            }
            double residual = impactResidual(rowIndex, constraints, matrix);
            double violation;
            if (row.isNormal()) {
                violation = row.lambda() > 0 ? Math.abs(residual) : Math.max(0, -residual);
            } else {
                double bound = row.staticCoefficient() * row.normalPartner().lambda();
                double limitTolerance = 1e-12 * Math.max(1, bound);
                if (bound <= limitTolerance) {
                    violation = 0;
                } else if (row.lambda() >= bound - limitTolerance) {
                    violation = Math.max(0, -residual);
                } else if (row.lambda() <= -bound + limitTolerance) {
                    violation = Math.max(0, residual);
                } else {
                    violation = Math.abs(residual);
                }
            }
            maximum = Math.max(maximum, violation);
        }
        return maximum;
    }

    /** Moves saturated sticking rows to kinetic friction instead of failing or reversing the slip. */
    private static void transitionImpactFriction(List<ImpactConstraint> constraints, double[][] matrix) {
        for (int rowIndex = 0; rowIndex < constraints.size(); rowIndex++) {
            ImpactConstraint row = constraints.get(rowIndex);
            if (row.isNormal() || row.isKinetic()) {
                continue;
            }
            double bound = row.staticCoefficient() * row.normalPartner().lambda();
            double limitTolerance = 1e-12 * Math.max(1, bound);
            if (bound <= limitTolerance) {
                continue;
            }
            double residual = impactResidual(rowIndex, constraints, matrix);
            boolean lowerExceeded = row.lambda() <= -bound + limitTolerance && residual > IMPACT_SOLVE_TOLERANCE;
            boolean upperExceeded = row.lambda() >= bound - limitTolerance && residual < -IMPACT_SOLVE_TOLERANCE;
            if (lowerExceeded || upperExceeded) {
                row.setKinetic(true, -Math.signum(row.lambda()));
                updateKineticImpulse(row);
            }
        }
    }

    /** Sets the kinetic impulse to oppose the sampled relative tangent velocity. */
    private static void updateKineticImpulse(ImpactConstraint tangent) {
        tangent.setLambda(-tangent.slipDirection() * tangent.kineticCoefficient() * tangent.normalPartner().lambda());
    }

    /** Clamps a static tangential impulse or updates its dependent kinetic value. */
    private static void updateTangentImpulse(ImpactConstraint tangent) {
        if (tangent.isKinetic()) {
            updateKineticImpulse(tangent);
            return;
        }
        double bound = tangent.staticCoefficient() * tangent.normalPartner().lambda();
        tangent.setLambda(Math.max(-bound, Math.min(bound, tangent.lambda())));
    }

    /** Returns a friction coefficient combined by the collider pair's geometric-mean convention. */
    private static double combineFriction(double first, double second) {
        double combined = Math.sqrt(first) * Math.sqrt(second);
        if (!Double.isFinite(combined)) {
            throw new IllegalArgumentException("Combined friction coefficient is outside the finite numeric range");
        }
        return combined;
    }

    /** Captures the symmetric world-axis inverse-mass matrix, including rotational coupling. */
    private static double[][] impactInverseMassMatrix(List<ImpactConstraint> constraints) {
        double[][] matrix = new double[constraints.size()][constraints.size()];
        for (int rowIndex = 0; rowIndex < constraints.size(); rowIndex++) {
            for (int otherIndex = 0; otherIndex <= rowIndex; otherIndex++) {
                double value = effectiveInverseMass(constraints.get(rowIndex), constraints.get(otherIndex));
                matrix[rowIndex][otherIndex] = value;
                matrix[otherIndex][rowIndex] = value;
            }
        }
        return matrix;
    }

    /** Returns the shared translational and rotational inverse mass for two contact axes. */
    private static double effectiveInverseMass(ImpactConstraint first, ImpactConstraint second) {
        double sum = 0;
        sum += impactContribution(first, second, first.row().contact().a());
        sum += impactContribution(first, second, first.row().contact().b());
        return sum;
    }

    /** Adds the common body's inverse mass and inertia contribution. */
    private static double impactContribution(ImpactConstraint first, ImpactConstraint second, PhysicalBody body) {
        double firstSign = impactSign(first, body);
        double secondSign = impactSign(second, body);
        if (firstSign == 0 || secondSign == 0) {
            return 0;
        }
        double dot = first.axisX() * second.axisX() + first.axisY() * second.axisY();
        Vec2 firstArm = first.row().arm(body);
        Vec2 secondArm = second.row().arm(body);
        double firstMoment = firstArm.x * first.axisY() - firstArm.y * first.axisX();
        double secondMoment = secondArm.x * second.axisY() - secondArm.y * second.axisX();
        return firstSign * secondSign * (dot / body.getMass() + firstMoment * secondMoment / body.getMomentOfInertia());
    }

    /** Returns a contact body's generalized sign, or zero if it does not participate. */
    private static double impactSign(ImpactConstraint row, PhysicalBody body) {
        if (row.row().contact().a() == body) {
            return -1;
        }
        if (row.row().contact().b() == body) {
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
        private final Vec2 armA;
        private final Vec2 armB;
        private final double normalSpeed;
        private final double tangentialSpeed;
        private ImpactConstraint normalConstraint;
        private ImpactConstraint tangentConstraint;

        private ImpactRow(RigidCollisionDetector.Contact contact, Vec2 armA, Vec2 armB, double normalSpeed, double tangentialSpeed) {
            this.contact = contact;
            this.armA = armA;
            this.armB = armB;
            this.normalSpeed = normalSpeed;
            this.tangentialSpeed = tangentialSpeed;
        }

        private RigidCollisionDetector.Contact contact() { return contact; }
        private Vec2 armA() { return armA; }
        private Vec2 armB() { return armB; }
        private Vec2 arm(PhysicalBody body) { return body == contact.a() ? armA : armB; }
        private double normalSpeed() { return normalSpeed; }
        private double tangentialSpeed() { return tangentialSpeed; }
        private ImpactConstraint normalConstraint() { return normalConstraint; }
        private void setNormalConstraint(ImpactConstraint constraint) { normalConstraint = constraint; }
        private ImpactConstraint tangentConstraint() { return tangentConstraint; }
        private void setTangentConstraint(ImpactConstraint constraint) { tangentConstraint = constraint; }
    }

    /** One normal or tangent velocity row in the simultaneous impact complementarity solve. */
    private static final class ImpactConstraint {
        private final ImpactRow row;
        private final double axisX;
        private final double axisY;
        private final double baseValue;
        private final boolean normal;
        private final double staticCoefficient;
        private final double kineticCoefficient;
        private double slipDirection;
        private double lambda;
        private boolean kinetic;
        private ImpactConstraint normalPartner;
        private ImpactConstraint tangentPartner;

        private ImpactConstraint(ImpactRow row, double axisX, double axisY, double baseValue, boolean normal, double staticCoefficient, double kineticCoefficient, double slipDirection) {
            this.row = row;
            this.axisX = axisX;
            this.axisY = axisY;
            this.baseValue = baseValue;
            this.normal = normal;
            this.staticCoefficient = staticCoefficient;
            this.kineticCoefficient = kineticCoefficient;
            this.slipDirection = slipDirection;
            kinetic = !normal && slipDirection != 0;
        }

        private ImpactRow row() { return row; }
        private double axisX() { return axisX; }
        private double axisY() { return axisY; }
        private double baseValue() { return baseValue; }
        private double staticCoefficient() { return staticCoefficient; }
        private double kineticCoefficient() { return kineticCoefficient; }
        private double slipDirection() { return slipDirection; }
        private double lambda() { return lambda; }
        private void setLambda(double lambda) { this.lambda = lambda; }
        private boolean isNormal() { return normal; }
        private boolean isKinetic() { return kinetic; }
        private ImpactConstraint normalPartner() { return normalPartner; }
        private ImpactConstraint tangentPartner() { return tangentPartner; }
        private void setNormalPartner(ImpactConstraint normal) { normalPartner = normal; }
        private void setTangentPartner(ImpactConstraint tangent) { tangentPartner = tangent; }
        private void setKinetic(boolean kinetic, double direction) {
            this.kinetic = kinetic;
            slipDirection = direction;
        }
    }
}
