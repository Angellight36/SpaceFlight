package com.angellight.spacegame.physics;

import com.angellight.spacegame.MassProperties;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Rigid mass with a parent-relative origin and a body-local center of mass. */
public interface PhysicalBody extends ReferenceFrame, MassProperties {
    double getGravitationalMass();

    default Vec3 getCenterOfMassPosition() {
        return VectorMath.add(getPosition(), getOrientation().rotate(getCenterOfMass()));
    }

    default Vec3 getCenterOfMassVelocity() {
        Vec3 offset = getOrientation().rotate(getCenterOfMass());
        return VectorMath.add(getVelocity(), VectorMath.cross(getAngularVelocity(), offset));
    }

    default Vec3 getCenterOfMassAcceleration() {
        Vec3 offset = getOrientation().rotate(getCenterOfMass());
        Vec3 omega = getAngularVelocity();
        return VectorMath.add(getAcceleration(), VectorMath.add(VectorMath.cross(getAngularAcceleration(), offset), VectorMath.cross(omega, VectorMath.cross(omega, offset))));
    }

    /** Applies a body-local force through the center of mass or at a local point. */
    void applyForce(Vec3 force);
    void applyForce(Vec3 force, Vec3 position);
    /** Applies body-local torque. */
    void applyTorque(Vec3 torque);
    /** Accumulators use parent axes. */
    Vec3 getAccumulatedForce();
    Vec3 getAccumulatedTorque();
    default void getAccumulatedTorque(Vec3 output) { output.set(getAccumulatedTorque()); }
    default void getAccumulatedForce(Vec3 output) { output.set(getAccumulatedForce()); }
    void clearForces();

    void applyImpulse(Vec3 impulse);
    void applyImpulse(Vec3 impulse, Vec3 position);
    void applyAngularImpulse(Vec3 impulse);
    Vec3 getAccumulatedImpulse();
    Vec3 getAccumulatedAngularImpulse();
    default void getAccumulatedAngularImpulse(Vec3 output) { output.set(getAccumulatedAngularImpulse()); }
    default void getAccumulatedImpulse(Vec3 output) { output.set(getAccumulatedImpulse()); }
    void clearImpulses();

    double getRestitutionCoefficient();
    void setRestitutionCoefficient(double coefficient);
    double getFrictionCoefficient();
    void setFrictionCoefficient(double coefficient);
}
