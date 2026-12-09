package com.angellight.spacegame.orbit;

/** Geometric form of an instantaneous two-body trajectory. */
public enum OrbitType {
    /** Closed conic with effectively zero eccentricity. */
    CIRCULAR,
    /** Closed noncircular conic. */
    ELLIPTIC,
    /** Open conic at the zero-energy boundary. */
    PARABOLIC,
    /** Open conic with positive orbital energy. */
    HYPERBOLIC,
    /** Motion along the radial line with negligible angular momentum. */
    RADIAL,
    /** Straight-line motion under zero relative attraction. */
    INERTIAL,
    /** Relative state from which a valid trajectory cannot be calculated. */
    DEGENERATE,
    /** Relative state outside the attractive two-body model. */
    UNSUPPORTED
}
