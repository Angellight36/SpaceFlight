package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

/** Reports a numerical collision failure with the authoritative interval left uncommitted. */
public final class CollisionResolutionException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    /**
     * Creates a collision failure with actionable state diagnostics.
     *
     * @param message description of the solver failure and its context
     */
    public CollisionResolutionException(String message) {
        super(message);
    }

    /**
     * Preserves the numerical cause alongside the diagnostic state.
     *
     * @param message description of the solver failure and its context
     * @param cause underlying solver exception
     */
    public CollisionResolutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
