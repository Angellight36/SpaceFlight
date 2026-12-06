package com.angellight.spacegame.world;

import java.util.Objects;
import com.angellight.spacegame.IDGenerator;

/** Selects the shared body presets with a fixed system for explicit spawning. */
public final class SystemBodyFactory {
    private final StarSystem starSystem;
    private final IDGenerator identification;

    SystemBodyFactory(IDGenerator identification, StarSystem starSystem) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.starSystem = Objects.requireNonNull(starSystem, "starSystem cannot be null");
        if (starSystem.getIdentification() != identification) {
            throw new IllegalArgumentException("Factory and system must share an IDGenerator");
        }
    }

    public BodyFactory star() {
        return BodyFactory.star(identification).setSpawnDestination(starSystem);
    }

    public BodyFactory planet() {
        return BodyFactory.planet(identification).setSpawnDestination(starSystem);
    }

    public BodyFactory asteroid() {
        return BodyFactory.asteroid(identification).setSpawnDestination(starSystem);
    }

    public BodyFactory moon() {
        return BodyFactory.moon(identification).setSpawnDestination(starSystem);
    }
}
