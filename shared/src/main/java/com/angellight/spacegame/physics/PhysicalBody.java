package com.angellight.spacegame.physics;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Identified rigid mass whose origin state is stored relative to its parent frame. */
public interface PhysicalBody extends ReferenceFrame {
    double getMass();

    /** Gravitational mass defaults to inertial mass for ordinary bodies. */
    default double getGravitationalMass() {
        return getMass();
    }

    /** Center-of-mass offset from the body origin, in body-local meters. */
    Vec2 getCenterOfMass();

    double getMomentOfInertia();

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

    /** Accumulated signed torque about the center of mass and in newton meters. */
    double getAccumulatedTorque();

    /** Clears prepared force and torque without changing motion. */
    void clearForces();
}
