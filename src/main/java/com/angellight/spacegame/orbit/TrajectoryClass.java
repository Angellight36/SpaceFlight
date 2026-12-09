package com.angellight.spacegame.orbit;

/** Future two-body disposition; a surface crossing takes precedence over bound/escape labels. */
public enum TrajectoryClass {
    /** Trajectory remains gravitationally bound without a predicted surface intersection. */
    BOUND,
    /** Trajectory escapes the reference without a predicted surface intersection. */
    ESCAPE,
    /** The projected path intersects the clearance surface. */
    SURFACE_INTERSECTING,
    /** Relative motion follows a line under zero attraction. */
    INERTIAL,
    /** A numerical or geometric degeneracy precludes a useful prediction. */
    DEGENERATE,
    /** The requested dynamics are outside the implemented conic model. */
    UNSUPPORTED
}
