package com.angellight.spacegame.orbit;

/** Future two-body disposition; a surface crossing takes precedence over bound/escape labels. */
public enum TrajectoryClass {
    BOUND, ESCAPE, SURFACE_INTERSECTING, INERTIAL, DEGENERATE, UNSUPPORTED
}
