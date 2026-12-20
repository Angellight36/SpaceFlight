package com.angellight.spacegame.server;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Configuration for one invocation of the headless runner. */
record HeadlessOptions(int updatesPerSecond, int substeps, double diagnosticsPerSecond, OptionalDouble duration, SimulationEnvironment environment, Optional<Path> saveDirectory, Optional<String> loadFile, Optional<String> saveFile, Optional<Path> diagnosticsFile, boolean unrestricted) {
    static final String USAGE = """
        SpaceFlight headless options

        --updates-per-second=240     Simulation updates per simulated second
        --unrestricted               Execute as fast as possible without wall-clock scheduling
        --substeps=1               Physics subdivisions per simulation update
        --diagnostics-per-second=1   Scheduled: positive integer reports per wall-clock second
                                    Unrestricted: finite, nonnegative reports per simulated second
                                    Use 0 in unrestricted mode for only the final report
        --duration=SECONDS           Additional simulated seconds (omit to run indefinitely)
        --environment=solar-system   New game: solar-system, single-planet, empty-space, or combat-test
        --save-directory=PATH        Save directory (default: ~/SpaceFlight/saves)
        --load=FILENAME               Start from a named save instead of generating a universe
        --save=FILENAME               Write a new save upon completion
        --diagnostics-file=PATH      Also write diagnostics to a new UTF-8 file
        --help                       Show this message
        """;

    /** Parses and validates command-line options, applying defaults and rejecting duplicates or unknown names. */
    static HeadlessOptions parse(String[] arguments) {

        Map<String, String> values = new LinkedHashMap<>();
        boolean unrestricted = false;
        for (String argument : arguments) {
            if (argument.equals("--unrestricted")) {
                unrestricted = true;
                continue;
            }
            int delimiter = argument.indexOf('=');
            if (!argument.startsWith("--") || delimiter <= 2 || delimiter == argument.length() - 1) {
                throw new IllegalArgumentException("Expected --name=value: " + argument);
            }
            String key = argument.substring(2, delimiter);
            if (values.putIfAbsent(key, argument.substring(delimiter + 1)) != null) {
                throw new IllegalArgumentException("Duplicate option --" + key);
            }
        }
        int updates = positiveInteger(values, "updates-per-second", 240, 1_000_000_000);
        int substeps = positiveInteger(values, "substeps", ServerLoop.DEFAULT_PHYSICS_SUBSTEPS, Integer.MAX_VALUE);
        double diagnostics = unrestricted ? unrestrictedDiagnosticFrequency(values.remove("diagnostics-per-second")) : positiveInteger(values, "diagnostics-per-second", 1, 1_000_000_000);
        OptionalDouble duration = duration(values.remove("duration"));
        String environmentName = values.remove("environment");
        Optional<String> load = Optional.ofNullable(values.remove("load"));
        if (environmentName != null && load.isPresent()) {
            throw new IllegalArgumentException("Choose either --environment or --load");
        }
        SimulationEnvironment environment = environmentName == null ? SimulationEnvironment.SOLAR_SYSTEM : SimulationEnvironment.fromArguments(new String[] { "--environment=" + environmentName });
        Optional<Path> saveDirectory = Optional.ofNullable(values.remove("save-directory")).map(Path::of);
        Optional<String> save = Optional.ofNullable(values.remove("save"));
        Optional<Path> diagnosticsFile = Optional.ofNullable(values.remove("diagnostics-file")).map(Path::of);
        if (!values.isEmpty()) {
            throw new IllegalArgumentException("Unknown option --" + values.keySet().iterator().next());
        }
        return new HeadlessOptions(updates, substeps, diagnostics, duration, environment, saveDirectory, load, save, diagnosticsFile, unrestricted);
    }

    private static double unrestrictedDiagnosticFrequency(String raw) {
        if (raw == null) {
            return 1;
        }
        try {
            double frequency = Double.parseDouble(raw);
            if (Double.isFinite(frequency) && frequency >= 0) {
                return frequency;
            }
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("--diagnostics-per-second must be finite and nonnegative in unrestricted mode", invalid);
        }
        throw new IllegalArgumentException("--diagnostics-per-second must be finite and nonnegative in unrestricted mode");
    }

    private static int positiveInteger(Map<String, String> values, String key, int fallback, int maximum) {
        String raw = values.remove(key);
        if (raw == null) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value >= 1 && value <= maximum) {
                return value;
            }
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("--" + key + " must be an integer from 1 to " + maximum, invalid);
        }
        throw new IllegalArgumentException("--" + key + " must be an integer from 1 to " + maximum);
    }

    private static OptionalDouble duration(String raw) {
        if (raw == null) {
            return OptionalDouble.empty();
        }
        try {
            double seconds = Double.parseDouble(raw);
            if (Double.isFinite(seconds) && seconds >= 0) {
                return OptionalDouble.of(seconds);
            }
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("--duration must be a nonnegative, finite number of seconds", invalid);
        }
        throw new IllegalArgumentException("--duration must be a nonnegative, finite number of seconds");
    }
}
