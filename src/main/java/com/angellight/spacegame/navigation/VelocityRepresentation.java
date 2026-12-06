package com.angellight.spacegame.navigation;

/** Selects the axes and target-motion convention used to display velocity. */
public enum VelocityRepresentation {
    UNIVERSE("Universe X/Y"),
    TARGET_UNIVERSE_AXES("Target relative · universe axes"),
    TARGET_ROTATING_AXES("Target relative · rotating axes"),
    TARGET_RADIAL_TANGENTIAL("Target relative · radial/tangential"),
    SURFACE_RADIAL_TANGENTIAL("Surface relative · radial/tangential");

    private final String displayName;

    VelocityRepresentation(String displayName) { this.displayName = displayName; }

    public String displayName() { return displayName; }
}
