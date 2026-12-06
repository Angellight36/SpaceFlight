package com.angellight.spacegame.snapshot;

/** Persistent identity within one world, with a display name and no live entity reference. */
public record EntityIdentity(long id, String name) {
}
