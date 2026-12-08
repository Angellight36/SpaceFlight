package com.angellight.spacegame.world;

/** Selects startup contents and an initial viewing scale; all modes use the same simulation systems. */
public enum SimulationEnvironment {
    SOLAR_SYSTEM("solar-system", 4e-6),
    SINGLE_PLANET("single-planet", 64),
    EMPTY_SPACE("empty-space", 64),
    COMBAT_TEST("combat-test", 32);

    private final String argument;
    private final double initialScale;

    SimulationEnvironment(String argument, double initialScale) {
        this.argument = argument;
        this.initialScale = initialScale;
    }

    public String getArgument() {
        return argument;
    }

    public double getInitialPixelsPerWorldUnit() {
        return initialScale;
    }

    /** No arguments preserves the solar system; modes use {@code --environment=<environment-name>}. */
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
