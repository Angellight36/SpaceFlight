package com.angellight.spacegame.snapshot;

/**
 * Persistent identity within one world, with a display name and no live entity reference.
 *
 * @param id persistent ID of the observable entity
 * @param name human-readable label shown by inspectors and overlays
 */
public record EntityIdentity(long id, String name) {
}
