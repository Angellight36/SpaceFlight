package com.angellight.spacegame.world;

import java.util.Objects;

/** Selects the shared body presets with a fixed system for explicit spawning. */
public final class SystemBodyFactory {
    private final StarSystem starSystem;

    SystemBodyFactory(StarSystem starSystem) {
        this.starSystem = Objects.requireNonNull(starSystem, "starSystem cannot be null");
    }

    public BodyFactory star() {
        return BodyFactory.star().setSpawnDestination(starSystem);
    }

    public BodyFactory planet() {
        return BodyFactory.planet().setSpawnDestination(starSystem);
    }

    public BodyFactory asteroid() {
        return BodyFactory.asteroid().setSpawnDestination(starSystem);
    }

    public BodyFactory moon() {
        return BodyFactory.moon().setSpawnDestination(starSystem);
    }
}
