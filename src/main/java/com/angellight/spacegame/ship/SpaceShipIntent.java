package com.angellight.spacegame.ship;

/** A pilot's normalized forward power and world heading target. */
public record SpaceShipIntent(double power, double desiredHeadingRadians, double headingReferenceAngularVelocity) {
    public static final SpaceShipIntent NONE = new SpaceShipIntent(0, 0, 0);

    /** Creates an intent whose heading is relative to the stationary universe frame. */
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
