package com.angellight.spacegame;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Configuration for one invocation of the headless runner. */
record HeadlessOptions(int updatesPerSecond, int substeps, int diagnosticsPerSecond, OptionalDouble duration, SimulationEnvironment environment, Optional<Path> saveDirectory, Optional<String> loadFile, Optional<String> saveFile, Optional<Path> diagnosticsFile) {
    static final String USAGE = """
            SpaceFlight headless options

            --updates-per-second=240      Fixed Engine simulation updates per wall-clock second
            --substeps=100               Physics subdivisions per simulation update
            --diagnostics-per-second=1    Diagnostic reports per wall-clock second
            --duration=SECONDS           Additional simulated seconds (omit to run indefinitely)
            --environment=solar-system   New game: solar-system, single-planet, or empty-space
            --save-directory=PATH        Save directory (default: ~/SpaceFlight/saves)
            --load=FILENAME               Start from a named save instead of generating a universe
            --save=FILENAME               Write a new save upon completion
            --diagnostics-file=PATH      Also write diagnostics to a new UTF-8 file
            --help                       Show this message
            """;

    static HeadlessOptions parse(String[] arguments) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String argument : arguments) {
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
        int substeps = positiveInteger(values, "substeps", 100, Integer.MAX_VALUE);
        int diagnostics = positiveInteger(values, "diagnostics-per-second", 1, 1_000_000_000);
        OptionalDouble duration = duration(values.remove("duration"));
        String environmentName = values.remove("environment");
        Optional<String> load = Optional.ofNullable(values.remove("load"));
        if (environmentName != null && load.isPresent()) throw new IllegalArgumentException("Choose either --environment or --load");
        SimulationEnvironment environment = environmentName == null ? SimulationEnvironment.SOLAR_SYSTEM : SimulationEnvironment.fromArguments(new String[] {"--environment=" + environmentName});
        Optional<Path> saveDirectory = Optional.ofNullable(values.remove("save-directory")).map(Path::of);
        Optional<String> save = Optional.ofNullable(values.remove("save"));
        Optional<Path> diagnosticsFile = Optional.ofNullable(values.remove("diagnostics-file")).map(Path::of);
        if (!values.isEmpty()) throw new IllegalArgumentException("Unknown option --" + values.keySet().iterator().next());
        return new HeadlessOptions(updates, substeps, diagnostics, duration, environment, saveDirectory, load, save, diagnosticsFile);
    }

    private static int positiveInteger(Map<String, String> values, String key, int fallback, int maximum) {
        String raw = values.remove(key);
        if (raw == null) return fallback;
        try {
            int value = Integer.parseInt(raw);
            if (value >= 1 && value <= maximum) return value;
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("--" + key + " must be an integer from 1 to " + maximum, invalid);
        }
        throw new IllegalArgumentException("--" + key + " must be an integer from 1 to " + maximum);
    }

    private static OptionalDouble duration(String raw) {
        if (raw == null) return OptionalDouble.empty();
        try {
            double seconds = Double.parseDouble(raw);
            if (Double.isFinite(seconds) && seconds >= 0) return OptionalDouble.of(seconds);
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("--duration must be a nonnegative, finite number of seconds", invalid);
        }
        throw new IllegalArgumentException("--duration must be a nonnegative, finite number of seconds");
    }
}
