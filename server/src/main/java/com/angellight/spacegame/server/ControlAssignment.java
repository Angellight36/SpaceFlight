package com.angellight.spacegame.server;

/** Transient IDs granted to one connection for camera tracking and manual thrust. */
record ControlAssignment(long structure, long left, long right) {
    boolean permits(long id) {
        return id == left || id == right;
    }
}
