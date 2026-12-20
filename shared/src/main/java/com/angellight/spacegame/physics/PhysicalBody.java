package com.angellight.spacegame.physics;

import com.angellight.spacegame.MassProperties;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Identified rigid mass whose origin state is stored relative to its parent frame. */
public interface PhysicalBody extends ReferenceFrame, MassProperties {
    /** Gravitational mass defaults to inertial mass for ordinary bodies. */
    default double getGravitationalMass() {
        return getMass();
    }

    /** Derives the parent-relative center-of-mass position from the fixed body-local offset. */
    default Vec2 getCenterOfMassPosition() {
        Vec2 offset = getOrientation().rotate(getCenterOfMass());
        Vec2 position = getPosition();
        return new Vec2(position.x + offset.x, position.y + offset.y);
    }

    /** Derives parent-relative center-of-mass velocity, including body rotation about its origin. */
    default Vec2 getCenterOfMassVelocity() {
        Vec2 offset = getOrientation().rotate(getCenterOfMass());
        Vec2 velocity = getVelocity();
        double angularVelocity = getAngularVelocity();
        return new Vec2(velocity.x - angularVelocity * offset.y, velocity.y + angularVelocity * offset.x);
    }

    /** Derives parent-relative center-of-mass acceleration from origin and angular motion. */
    default Vec2 getCenterOfMassAcceleration() {
        Vec2 offset = getOrientation().rotate(getCenterOfMass());
        Vec2 acceleration = getAcceleration();
        double angularVelocity = getAngularVelocity();
        double angularAcceleration = getAngularAcceleration();
        double angularVelocitySquared = angularVelocity * angularVelocity;
        return new Vec2(acceleration.x - angularAcceleration * offset.y - angularVelocitySquared * offset.x,
                acceleration.y + angularAcceleration * offset.x - angularVelocitySquared * offset.y);
    }

    /** Applies a body-local force through the center of mass. */
    void applyForce(Vec2 force);

    /** Applies a body-local force at a body-local point, measuring torque about the center of mass. */
    void applyForce(Vec2 force, Vec2 position);

    /** Adds signed torque about the center of mass in newton meters. */
    void applyTorque(double torque);

    /** Accumulated force in parent-relative axes and newtons. */
    Vec2 getAccumulatedForce();

    /** Writes the accumulated parent-relative force into caller-owned storage. */
    default void getAccumulatedForce(Vec2 output) {
        Vec2 force = getAccumulatedForce();
        output.x = force.x;
        output.y = force.y;
    }

    /** Accumulated signed torque about the center of mass and in newton meters. */
    double getAccumulatedTorque();

    /** Clears prepared force and torque without changing motion. */
    void clearForces();

    /** Requests an instantaneous body-local impulse through the center of mass. */
    void applyImpulse(Vec2 impulse);

    /** Requests an instantaneous body-local impulse at a body-local point. */
    void applyImpulse(Vec2 impulse, Vec2 position);

    /** Requests an instantaneous signed angular impulse about the center of mass. */
    void applyAngularImpulse(double angularImpulse);

    /** Accumulated requested impulse in parent-relative axes and newton seconds. */
    Vec2 getAccumulatedImpulse();

    /** Writes the accumulated parent-relative impulse into caller-owned storage. */
    default void getAccumulatedImpulse(Vec2 output) {
        Vec2 impulse = getAccumulatedImpulse();
        output.x = impulse.x;
        output.y = impulse.y;
    }

    /** Accumulated requested angular impulse about the center of mass. */
    double getAccumulatedAngularImpulse();

    /** Clears requested impulses without changing motion. */
    void clearImpulses();

    /** Requests translation in the immediate parent's axes and angular displacement in radians. */
    void applyDisplacement(Vec2 parentRelativeTranslation, double angularDisplacement);

    /** Requests translation in the immediate parent's axes without rotation. */
    default void applyDisplacement(Vec2 parentRelativeTranslation) {
        applyDisplacement(parentRelativeTranslation, 0);
    }

    /** Accumulated requested translation in the immediate parent's axes. */
    Vec2 getAccumulatedDisplacement();

    /** Accumulated requested angular displacement in radians. */
    double getAccumulatedAngularDisplacement();

    /** Clears requested displacements without changing pose. */
    void clearDisplacements();

    /** {@return the normal restitution coefficient, constrained to the inclusive range zero to one} */
    double getRestitutionCoefficient();

    /** Sets the normal restitution coefficient, constrained to the inclusive range zero to one. */
    void setRestitutionCoefficient(double coefficient);

    /** {@return the configured friction coefficient, which is inactive during this collision-response stage} */
    double getFrictionCoefficient();

    /** Sets a nonnegative friction coefficient. Tangential friction response is deferred. */
    void setFrictionCoefficient(double coefficient);
}
