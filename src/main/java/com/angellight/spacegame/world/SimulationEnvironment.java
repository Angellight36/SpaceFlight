package com.angellight.spacegame.world;

/** Selects startup contents and an initial viewing scale; all modes use the same simulation systems. */
public enum SimulationEnvironment {
    /** Starter multi-body solar system. */
    SOLAR_SYSTEM("solar-system", 4e-6),
    /** Single planetary surface for focused flight and landing. */
    SINGLE_PLANET("single-planet", 64),
    /** Empty celestial world for unrestricted flight. */
    EMPTY_SPACE("empty-space", 64),
    /** Combat test world without celestial bodies. */
    COMBAT_TEST("combat-test", 32);

    private final String argument;
    private final double initialScale;

    SimulationEnvironment(String argument, double initialScale) {
        this.argument = argument;
        this.initialScale = initialScale;
    }

    /**
     * Exposes the name accepted in the launcher environment option.
     *
     * @return stable token following {@code --environment=}
     */
    public String getArgument() {
        return argument;
    }

    /**
     * Reads the default camera scale for this environment.
     *
     * @return initial pixels per world meter
     */
    public double getInitialPixelsPerWorldUnit() {
        return initialScale;
    }

    /**
     * No arguments preserves the solar system; modes use {@code --environment=<environment-name>}.
     *
     * @param arguments empty for the default, or one {@code --environment=} option
     * @return chosen environment preset
     * @throws IllegalArgumentException if the argument list does not name a supported environment
     */
    public static SimulationEnvironment fromArguments(String[] arguments) {
        if (arguments.length == 0) {
            return SOLAR_SYSTEM;
        }
        if (arguments.length == 1) {
            for (SimulationEnvironment environment : values()) {
                if (arguments[0].equals("--environment=" + environment.argument)) {
                    return environment;
                }
            }
        }
        throw new IllegalArgumentException("Use --environment=solar-system, --environment=single-planet, --environment=empty-space, or --environment=combat-test");
    }
}
