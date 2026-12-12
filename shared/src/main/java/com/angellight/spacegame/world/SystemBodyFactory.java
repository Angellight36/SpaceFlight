package com.angellight.spacegame.world;

import java.util.Objects;
import com.angellight.spacegame.IDGenerator;

/** Selects the shared body presets with a fixed system for explicit spawning. */
public final class SystemBodyFactory {
    private final StarSystem starSystem;
    private final IDGenerator identification;

    /** Binds preset builders to a system sharing the supplied identity generator. */
    SystemBodyFactory(IDGenerator identification, StarSystem starSystem) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.starSystem = Objects.requireNonNull(starSystem, "starSystem cannot be null");
        if (starSystem.getIdentification() != identification) {
            throw new IllegalArgumentException("Factory and system must share an IDGenerator");
        }
    }

    /**
     * Creates a star preset configured to spawn into this system.
     *
     * @return builder that spawns a star into the configured system
     */
    public BodyFactory star() {
        return BodyFactory.star(identification).setSpawnDestination(starSystem);
    }

    /**
     * Creates a planet preset configured to spawn into this system.
     *
     * @return builder that spawns a planet into the configured system
     */
    public BodyFactory planet() {
        return BodyFactory.planet(identification).setSpawnDestination(starSystem);
    }

    /**
     * Creates an asteroid preset configured to spawn into this system.
     *
     * @return builder that spawns an asteroid into the configured system
     */
    public BodyFactory asteroid() {
        return BodyFactory.asteroid(identification).setSpawnDestination(starSystem);
    }

    /**
     * Creates a moon preset configured to spawn into this system.
     *
     * @return builder that spawns a moon into the configured system
     */
    public BodyFactory moon() {
        return BodyFactory.moon(identification).setSpawnDestination(starSystem);
    }
}
