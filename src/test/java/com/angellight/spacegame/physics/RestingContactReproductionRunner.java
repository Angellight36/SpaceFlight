package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import com.angellight.spacegame.ship.SpaceShipIntent;

/** Runs retained, deterministic 240 TPS contact scenarios and writes their opt-in solver traces. */
public final class RestingContactReproductionRunner {
    private static final long SEED = 20261207;
    private static final int TICKS_PER_SECOND = DeterministicPhysicsScenario.BASELINE_TICKS_PER_SECOND;
    private static final int SUBDIVISIONS = DeterministicPhysicsScenario.BASELINE_SUBDIVISIONS;
    private static final double PLANET_OMEGA = 2 * Math.PI / 86400;

    private RestingContactReproductionRunner() { }

    /** Executes each scenario for the requested duration; the zero-input baseline is repeated for comparison. */
    public static void main(String[] arguments) throws IOException {
        double seconds = arguments.length > 0 ? Double.parseDouble(arguments[0]) : 60;
        Path outputDirectory = arguments.length > 1 ? Path.of(arguments[1]) : Path.of("investigations", "resting-contact-reproduction-2026-12-07", "run-01");
        String requestedScenario = arguments.length > 2 ? arguments[2] : "all";
        boolean sampleEverySubdivision = arguments.length > 3 && Boolean.parseBoolean(arguments[3]);
        if (!Double.isFinite(seconds) || seconds <= 0 || seconds * TICKS_PER_SECOND > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Duration must be positive, finite and representable as fixed ticks");
        }
        int ticks = (int) Math.round(seconds * TICKS_PER_SECOND);
        ScenarioRequest[] requests = scenarios();
        Files.createDirectories(outputDirectory);
        Path summaryPath = outputDirectory.resolve("summary.csv");
        try (BufferedWriter summary = Files.newBufferedWriter(summaryPath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            summary.write("scenario,run,seed,ticks,tps,subdivisions,input_power,final_x_m,final_y_m,final_vx_mps,final_vy_mps,final_heading_rad,final_omega_radps,final_detector_gap_m,first_correction_tick,total_trajectory_checks,total_constraint_iterations,total_friction_iterations,total_overlap_corrections,total_impacts,total_convergence_failures");
            summary.newLine();
            Outcome baseline = null;
            for (ScenarioRequest request : requests) {
                if (!requestedScenario.equals("all") && !requestedScenario.equals(request.name())) {
                    continue;
                }
                int repeats = request.name().equals("rest-angle-0") ? 2 : 1;
                for (int repeat = 1; repeat <= repeats; repeat++) {
                    Outcome outcome = run(request, repeat, ticks, outputDirectory, sampleEverySubdivision);
                    writeSummary(summary, request, repeat, ticks, outcome);
                    System.out.printf(Locale.ROOT, "%s run=%d seconds=%.3f gap=%.9g m checks=%d impacts=%d overlaps=%d firstCorrectionTick=%d%n", request.name(), repeat, seconds, outcome.finalState().gap(), outcome.trajectoryChecks(), outcome.impacts(), outcome.overlapCorrections(), outcome.firstCorrectionTick());
                    if (request.name().equals("rest-angle-0")) {
                        if (baseline == null) {
                            baseline = outcome;
                        } else {
                            requireRepeatable(baseline, outcome, request.name());
                        }
                    }
                }
            }
        }
    }

    private static Outcome run(ScenarioRequest request, int repeat, int ticks, Path outputDirectory, boolean sampleEverySubdivision) throws IOException {
        DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(request.configuration());
        Path tracePath = outputDirectory.resolve(request.name() + "-run-" + repeat + ".csv");
        long checks = 0;
        long constraints = 0;
        long friction = 0;
        long corrections = 0;
        long impacts = 0;
        long failures = 0;
        long firstCorrectionTick = -1;
        RigidContactDetectorSummary finalSample = null;
        try (RigidContactTrace trace = RigidContactTrace.open(tracePath, sampleEverySubdivision)) {
            scenario.enableTrace(trace);
            for (int tick = 0; tick < ticks; tick++) {
                scenario.advanceTicks(1);
                RigidCollisionAdvancer.Work work = scenario.simulation().rigidCollisionWork();
                checks += work.trajectoryChecks();
                constraints += work.constraintIterations();
                friction += work.frictionIterations();
                corrections += work.overlapCorrections();
                impacts += work.impactEvents();
                failures += work.convergenceFailures();
                if (firstCorrectionTick < 0 && work.overlapCorrections() > 0) {
                    firstCorrectionTick = tick;
                }
                if ((tick + 1) % (10 * TICKS_PER_SECOND) == 0) {
                    System.out.printf(Locale.ROOT, "progress %s run=%d simulated=%.0f s checks=%d impacts=%d overlaps=%d%n", request.name(), repeat, (tick + 1d) / TICKS_PER_SECOND, checks, impacts, corrections);
                }
            }
            if (trace.failureMessage() != null) {
                throw new IOException("Diagnostic trace failed for " + request.name() + ": " + trace.failureMessage());
            }
        }
        PhysicalBody ship = scenario.ship().physicalBody;
        RigidCollisionDetector.Contact contact = new RigidCollisionDetector().contactAtCurrentState(ship, scenario.planet());
        double gap = contact == null ? Double.NaN : contact.separation();
        var position = ship.getPosition();
        var velocity = ship.getVelocity();
        finalSample = new RigidContactDetectorSummary(scenario.state().getSimulationSeconds(), position.x, position.y, velocity.x, velocity.y, ship.getHeading().getTheta(), ship.getAngularVelocity(), gap);
        return new Outcome(finalSample, checks, constraints, friction, corrections, impacts, failures, firstCorrectionTick);
    }

    private static void writeSummary(BufferedWriter writer, ScenarioRequest request, int repeat, int ticks, Outcome outcome) throws IOException {
        DeterministicPhysicsScenario.Configuration configuration = request.configuration();
        RigidContactDetectorSummary sample = outcome.finalState();
        writer.write(String.format(Locale.ROOT, "%s,%d,%d,%d,%d,%d,%.9g,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g,%.17g,%d,%d,%d,%d,%d,%d,%d", request.name(), repeat, configuration.seed(), ticks, configuration.ticksPerSecond(), configuration.subdivisions(), configuration.input().power(), sample.x(), sample.y(), sample.velocityX(), sample.velocityY(), sample.heading(), sample.angularVelocity(), sample.gap(), outcome.firstCorrectionTick(), outcome.trajectoryChecks(), outcome.constraintIterations(), outcome.frictionIterations(), outcome.overlapCorrections(), outcome.impacts(), outcome.convergenceFailures()));
        writer.newLine();
        writer.flush();
    }

    private static void requireRepeatable(Outcome first, Outcome second, String name) {
        RigidContactDetectorSummary a = first.finalState();
        RigidContactDetectorSummary b = second.finalState();
        if (first.trajectoryChecks() != second.trajectoryChecks() || first.constraintIterations() != second.constraintIterations() || first.frictionIterations() != second.frictionIterations() || first.overlapCorrections() != second.overlapCorrections() || first.impacts() != second.impacts() || first.convergenceFailures() != second.convergenceFailures() || !close(a.x(), b.x()) || !close(a.y(), b.y()) || !close(a.velocityX(), b.velocityX()) || !close(a.velocityY(), b.velocityY()) || !close(a.heading(), b.heading()) || !close(a.angularVelocity(), b.angularVelocity()) || !close(a.gap(), b.gap())) {
            throw new IllegalStateException("Repeated deterministic scenario diverged: " + name + "; first=" + first + "; second=" + second);
        }
    }

    private static boolean close(double first, double second) {
        if (Double.isNaN(first) && Double.isNaN(second)) {
            return true;
        }
        return Math.abs(first - second) <= 1e-8 * Math.max(1, Math.max(Math.abs(first), Math.abs(second)));
    }

    private static ScenarioRequest[] scenarios() {
        ScenarioRequest[] requests = new ScenarioRequest[9];
        requests[0] = new ScenarioRequest("rest-angle-0", config(0, 0, 0, 0, 0, 0, SpaceShipIntent.NONE));
        requests[1] = new ScenarioRequest("rest-angle-037", config(0.37, 0, 0, 0, 0, 0, SpaceShipIntent.NONE));
        requests[2] = new ScenarioRequest("rest-angle-121", config(1.21, 0, 0, 0, 0, 0, SpaceShipIntent.NONE));
        requests[3] = new ScenarioRequest("headfirst-zero-thrust", config(0.4, 0.05, Math.PI, -0.001, 0, 0, SpaceShipIntent.NONE));
        double inwardHeading = 0.4 + Math.PI;
        requests[4] = new ScenarioRequest("headfirst-sustained-inward-thrust", config(0.4, 0, Math.PI, 0, 0, 0, new SpaceShipIntent(1, inwardHeading, PLANET_OMEGA)));
        requests[5] = new ScenarioRequest("resting-rotation-input", config(0.4, 0, Math.PI, 0, 0, 0, new SpaceShipIntent(0.1, 0.4, PLANET_OMEGA)));
        requests[6] = new ScenarioRequest("rest-zero-spin", config(0, 0, 0, 0, 0, 0, 0, SpaceShipIntent.NONE));
        requests[7] = new ScenarioRequest("rest-angle-0-universe-frame", config(0, 0, 0, 0, 0, 0, PLANET_OMEGA, false, SpaceShipIntent.NONE));
        requests[8] = new ScenarioRequest("rest-rotating-no-friction", config(0, 0, 0, 0, 0, 0, PLANET_OMEGA, true, false, SpaceShipIntent.NONE));
        return requests;
    }

    private static DeterministicPhysicsScenario.Configuration config(double angle, double clearance, double orientationOffset, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, SpaceShipIntent input) {
        return new DeterministicPhysicsScenario.Configuration(SEED, angle, clearance, orientationOffset, radialVelocity, tangentialVelocity, relativeAngularVelocity, PLANET_OMEGA, TICKS_PER_SECOND, SUBDIVISIONS, input);
    }

    private static DeterministicPhysicsScenario.Configuration config(double angle, double clearance, double orientationOffset, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, double planetOmega, SpaceShipIntent input) {
        return new DeterministicPhysicsScenario.Configuration(SEED, angle, clearance, orientationOffset, radialVelocity, tangentialVelocity, relativeAngularVelocity, planetOmega, TICKS_PER_SECOND, SUBDIVISIONS, input);
    }

    private static DeterministicPhysicsScenario.Configuration config(double angle, double clearance, double orientationOffset, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, double planetOmega, boolean parented, SpaceShipIntent input) {
        return new DeterministicPhysicsScenario.Configuration(SEED, angle, clearance, orientationOffset, radialVelocity, tangentialVelocity, relativeAngularVelocity, planetOmega, TICKS_PER_SECOND, SUBDIVISIONS, input, parented);
    }

    private static DeterministicPhysicsScenario.Configuration config(double angle, double clearance, double orientationOffset, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, double planetOmega, boolean parented, boolean planetaryFriction, SpaceShipIntent input) {
        return new DeterministicPhysicsScenario.Configuration(SEED, angle, clearance, orientationOffset, radialVelocity, tangentialVelocity, relativeAngularVelocity, planetOmega, TICKS_PER_SECOND, SUBDIVISIONS, input, parented, planetaryFriction);
    }

    private record ScenarioRequest(String name, DeterministicPhysicsScenario.Configuration configuration) { }
    private record RigidContactDetectorSummary(double simulationSeconds, double x, double y, double velocityX, double velocityY, double heading, double angularVelocity, double gap) { }
    private record Outcome(RigidContactDetectorSummary finalState, long trajectoryChecks, long constraintIterations, long frictionIterations, long overlapCorrections, long impacts, long convergenceFailures, long firstCorrectionTick) { }
}
