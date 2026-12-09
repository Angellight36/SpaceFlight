package com.angellight.spacegame.ship;

/**
 * A pilot's normalized forward power and world heading target.
 *
 * @param power finite requested forward-thrust fraction from zero to one
 * @param desiredHeadingRadians desired absolute ship orientation in radians, wrapped to a signed turn
 * @param headingReferenceAngularVelocity angular velocity of the heading reference in rad/s, used by the steering
 *     controller
 */
public record SpaceShipIntent(double power, double desiredHeadingRadians, double headingReferenceAngularVelocity) {
    public static final SpaceShipIntent NONE = new SpaceShipIntent(0, 0, 0);

    /**
     * Creates an intent whose heading is relative to the stationary universe frame.
     *
     * @param power finite requested forward-thrust fraction from zero to one
     * @param desiredHeadingRadians desired absolute ship orientation in radians, wrapped to a signed turn
     * @throws IllegalArgumentException if power is outside the finite range from zero to one, or either angular
     *     input is nonfinite
     */
    public SpaceShipIntent(double power, double desiredHeadingRadians) {
        this(power, desiredHeadingRadians, 0);
    }

    /**
     * Validates power and finite angular values, normalizes heading to the signed turn,
     * and clears heading data for zero power. Heading is in radians and reference angular velocity is in radians per second.
     */
    public SpaceShipIntent {
        if (!Double.isFinite(power) || power < 0 || power > 1) {
            throw new IllegalArgumentException("Forward power must be between zero and one");
        }
        if (!Double.isFinite(desiredHeadingRadians)) {
            throw new IllegalArgumentException("Desired heading must be finite");
        }
        if (!Double.isFinite(headingReferenceAngularVelocity)) {
            throw new IllegalArgumentException("Heading reference angular velocity must be finite");
        }
        desiredHeadingRadians = Math.atan2(Math.sin(desiredHeadingRadians), Math.cos(desiredHeadingRadians));
        if (power == 0) {
            desiredHeadingRadians = 0;
            headingReferenceAngularVelocity = 0;
        }
    }
}
