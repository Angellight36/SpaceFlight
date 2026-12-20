package com.angellight.spacegame.server;

import java.util.List;

/** Transient IDs granted to one connection for tracking and manual thrust. */
record ControlAssignment(long structure, List<Long> components) {
    ControlAssignment {
        components = List.copyOf(components);
    }

    boolean permits(long id) { return components.contains(id); }
}
