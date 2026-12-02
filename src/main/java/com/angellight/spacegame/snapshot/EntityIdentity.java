package com.angellight.spacegame.snapshot;

/** Session-local entity identity and display name, without a reference to a mutable entity. */
public record EntityIdentity(long id, String name) {
}
