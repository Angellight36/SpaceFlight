package com.angellight.spacegame.navigation;

/** Selects the axes and target-motion convention used to display velocity. */
public enum VelocityRepresentation {
    /** Uses inertial position and velocity in universe axes. */
    UNIVERSE("Universe X/Y/Z"),
    /** Subtracts the target's motion and retains universe axes. */
    TARGET_UNIVERSE_AXES("Target relative · universe axes"),
    /** Expresses the inertial relative velocity in the target's current axes. */
    TARGET_ROTATING_AXES("Target relative · rotating axes"),
    /** Projects inertial relative velocity onto the outward radial speed and tangential speed magnitude. */
    TARGET_RADIAL_TANGENTIAL("Target relative · radial/tangential"),
    /** Removes local surface rotation before projecting onto radial and tangential axes. */
    SURFACE_RADIAL_TANGENTIAL("Surface relative · radial/tangential");

    private final String displayName;

    VelocityRepresentation(String displayName) { this.displayName = displayName; }

    /**
     * Supplies a readable label for the inspection selector.
     *
     * @return display label for the coordinate representation
     */
    public String displayName() { return displayName; }
}
