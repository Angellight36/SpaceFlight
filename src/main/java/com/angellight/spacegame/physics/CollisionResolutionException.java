package com.angellight.spacegame.physics;

/** Reports a numerical collision failure with the authoritative interval left uncommitted. */
public final class CollisionResolutionException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    /** Creates a collision failure with actionable state diagnostics. */
    public CollisionResolutionException(String message) {
        super(message);
    }

    /** Preserves the numerical cause alongside the diagnostic state. */
    public CollisionResolutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
