package com.angellight.spacegame.physics;

import com.angellight.engine.Registry;

/**
 * Integrates registered physical state independently of the entities that own
 * it.
 */
public class PhysicsRegistry {
    public final Registry<PhysicalBody> bodies = new Registry<>();

    /**
     * Advances physical state once, after ship and universe forces have been
     * prepared. Uses semi-implicit Euler: acceleration updates velocity and
     * consumes forces, then velocity updates position. This convenience method
     * performs no collision solving; GameSimulation uses the split phases below.
     *
     * @throws IllegalArgumentException if secondsPerStep is not positive and
     *                                  finite;
     *                                  no registered state changes when validation
     *                                  fails
     */
    public void update(double secondsPerStep) {
        updateVelocities(secondsPerStep);
        updatePositions(secondsPerStep);
    }

    /**
     * Integrates prepared forces into velocities and clears them, leaving positions
     * available for contact solving.
     */
    public void updateVelocities(double secondsPerStep) {
        requireValidTimestep(secondsPerStep);
        for (PhysicalBody body : bodies) {
            integrateVelocity(body, secondsPerStep);
        }
    }

    /**
     * Advances positions using the current, optionally collision-corrected
     * velocities; does not consume forces.
     */
    public void updatePositions(double secondsPerStep) {
        requireValidTimestep(secondsPerStep);
        for (PhysicalBody body : bodies) {
            var position = body.getPositionRef();
            var velocity = body.getVelocityRef();
            position.x += velocity.x * secondsPerStep;
            position.y += velocity.y * secondsPerStep;
            var angularVelocity = body.getAngularVelocity();
            if (angularVelocity != 0) {
                body.getHeadingRef().addAngle(angularVelocity * secondsPerStep);
            }
        }
    }

    private void requireValidTimestep(double secondsPerStep) {
        if (!Double.isFinite(secondsPerStep) || secondsPerStep <= 0) {
            throw new IllegalArgumentException("Timestep must be positive and finite");
        }
    }

    private void integrateVelocity(PhysicalBody body, double secondsPerStep) {
        var acceleration = body.getAccelerationRef();
        var velocity = body.getVelocityRef();
        var force = body.getAccumulatedForceRef();
        var mass = body.getMass();

        acceleration.x = force.x / mass;
        acceleration.y = force.y / mass;

        velocity.x += acceleration.x * secondsPerStep;
        velocity.y += acceleration.y * secondsPerStep;

        double angularAcceleration = body.getAccumulatedTorque() / body.getMomentOfInertia();

        body.setAngularAcceleration(angularAcceleration);
        body.setAngularVelocity(body.getAngularVelocity() + angularAcceleration * secondsPerStep);

        body.clearForces();
    }
}
