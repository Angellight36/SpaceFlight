package com.angellight.spacegame.ship;

import java.util.Objects;

import com.angellight.spacegame.physics.PhysicalBody;

/** Requests bounded-response torque from heading error and relative angular velocity. */
public final class FlightController {
    private final Configuration configuration;

    /**
     * Creates a controller using explicit proportional and derivative gains.
     *
     * @param configuration proportional and derivative gains used to request steering torque
     */
    public FlightController(Configuration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
    }

    /**
     * Returns the requested torque; thruster capability is enforced by the allocator.
     *
     * @param body physical body providing current heading, angular velocity and inertia
     * @param intent immutable forward-thrust, desired heading and heading-rate command
     * @return requested signed torque in N·m before thruster allocation, or zero for an idle command
     */
    public double requestTorque(PhysicalBody body, SpaceShipIntent intent) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(intent, "intent");
        if (intent.power() == 0) {
            return 0;
        }
        double error = intent.desiredHeadingRadians() - body.getHeading().getTheta();
        error = Math.atan2(Math.sin(error), Math.cos(error));
        double relativeAngularVelocity = body.getAngularVelocity() - intent.headingReferenceAngularVelocity();
        double angularAcceleration = configuration.proportionalGain() * error - configuration.derivativeGain() * relativeAngularVelocity;
        double torque = body.getMomentOfInertia() * angularAcceleration;
        if (!Double.isFinite(torque)) {
            return Math.copySign(Double.MAX_VALUE, angularAcceleration);
        }
        return torque;
    }

    /** {@return the immutable tuning used by this controller} */
    public Configuration configuration() { return configuration; }

    /**
     * PD gains use seconds: proportional gain in s\u207b² and derivative gain in s\u207b¹.
     *
     * @param proportionalGain positive finite angular acceleration gain for heading error, in s⁻²
     * @param derivativeGain nonnegative finite damping gain for angular velocity error, in s⁻¹
     */
    public record Configuration(double proportionalGain, double derivativeGain) {
        /** Starter gains provide critical damping before thruster saturation. */
        public static final Configuration STARTER = new Configuration(9, 6);

        /**
         * Validates the gains used for heading correction and angular rate damping.
         *
         * @param proportionalGain positive finite angular acceleration gain for heading error, in s⁻²
         * @param derivativeGain nonnegative finite damping gain for angular velocity error, in s⁻¹
         * @throws IllegalArgumentException if either gain is nonfinite, the proportional gain is nonpositive, or
         *     the derivative gain is negative
         */
        public Configuration {
            if (!Double.isFinite(proportionalGain) || proportionalGain <= 0) {
                throw new IllegalArgumentException("Proportional gain must be positive and finite");
            }
            if (!Double.isFinite(derivativeGain) || derivativeGain < 0) {
                throw new IllegalArgumentException("Derivative gain must be nonnegative and finite");
            }
        }
    }
}
