package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.construction.PointConnection;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures the native construction-body step across sparse, constrained, touching and thrust workloads. */
public final class JoltPhysicsBenchmark {
    private static final double STEP_SECONDS = 1d / 240;
    private static final int[] COMPONENT_COUNTS = {10, 100, 500, 1000, 5000};
    private static final int[] WORKER_COUNTS = {1, 4};

    private JoltPhysicsBenchmark() { }

    public static void main(String[] arguments) {
        int repeats = arguments.length > 0 ? Integer.parseInt(arguments[0]) : 5;
        int warmupSteps = arguments.length > 1 ? Integer.parseInt(arguments[1]) : 30;
        int measuredSteps = arguments.length > 2 ? Integer.parseInt(arguments[2]) : 120;
        if (repeats < 3 || warmupSteps < 1 || measuredSteps < 1) {
            throw new IllegalArgumentException("Use at least three repeats and positive warmup and measurement counts");
        }
        System.out.println("workload components workers repeats warmup_steps measured_steps median_ms_per_step median_component_steps_per_second max_connection_error_m max_contact_penetration_m last_step_contacts");
        for (Workload workload : Workload.values()) {
            for (int componentCount : COMPONENT_COUNTS) {
                if (componentCount > workload.maximumCount) {
                    continue;
                }
                for (int workers : WORKER_COUNTS) {
                    Result result = measure(workload, componentCount, workers, repeats, warmupSteps, measuredSteps);
                    System.out.printf(Locale.ROOT, "%s %d %d %d %d %d %.6f %.2f %.9g %.9g %d%n", workload.label, componentCount, workers, repeats,
                            warmupSteps, measuredSteps, result.medianMillisecondsPerStep, componentCount / (result.medianMillisecondsPerStep / 1000d),
                            result.maximumConnectionError, result.maximumContactPenetration, result.lastStepContacts);
                }
            }
        }
    }

    private static Result measure(Workload workload, int componentCount, int workers, int repeats, int warmupSteps, int measuredSteps) {
        double[] stepTimes = new double[repeats];
        double maximumConnectionError = 0;
        double maximumContactPenetration = 0;
        int lastStepContacts = 0;
        for (int repeat = 0; repeat < repeats; repeat++) {
            Fixture fixture = createFixture(workload, componentCount);
            try (JoltPhysicsSpace physics = new JoltPhysicsSpace(fixture.state, workers)) {
                advance(fixture, physics, warmupSteps);
                long start = System.nanoTime();
                advance(fixture, physics, measuredSteps);
                long elapsed = System.nanoTime() - start;
                stepTimes[repeat] = elapsed / (double) measuredSteps / 1_000_000d;
                maximumConnectionError = Math.max(maximumConnectionError, maximumConnectionError(fixture.state));
                maximumContactPenetration = Math.max(maximumContactPenetration, physics.lastStepMaximumPenetration());
                lastStepContacts = Math.max(lastStepContacts, physics.lastStepContactCount());
            }
        }
        Arrays.sort(stepTimes);
        return new Result(stepTimes[stepTimes.length / 2], maximumConnectionError, maximumContactPenetration, lastStepContacts);
    }

    private static void advance(Fixture fixture, JoltPhysicsSpace physics, int steps) {
        for (int step = 0; step < steps; step++) {
            for (ForceComponent force : fixture.forces) {
                force.generateForce();
            }
            physics.step(STEP_SECONDS);
        }
    }

    static Fixture createFixture(Workload workload, int componentCount) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        List<ForceComponent> forces = new ArrayList<>();
        if (workload == Workload.SPARSE) {
            createSparse(state, componentCount);
        } else if (workload == Workload.CHAIN) {
            createChain(state, componentCount);
        } else if (workload == Workload.BRANCH) {
            createBranch(state, componentCount);
        } else if (workload == Workload.TOUCHING) {
            createTouching(state, componentCount);
        } else if (workload == Workload.SUSTAINED_THRUST) {
            createFreeThrust(state, componentCount, forces);
        } else {
            createThrust(state, componentCount, forces);
        }
        return new Fixture(state, forces);
    }

    private static void createSparse(GameState state, int count) {
        for (int index = 0; index < count; index++) {
            Vec3 position = gridPosition(index, 20);
            body(state, new Sphere(0.5), 2, 1, position);
        }
    }

    private static void createChain(GameState state, int count) {
        PhysicalComponent previous = null;
        for (int index = 0; index < count; index++) {
            PhysicalComponent current = body(state, new Sphere(0.25), 1, 0.125, new Vec3(index * 2, 0));
            if (previous != null) {
                connect(state, previous, new Vec3(1, 0), current, new Vec3(-1, 0));
            }
            previous = current;
        }
    }

    private static void createBranch(GameState state, int count) {
        PhysicalComponent hub = body(state, new Sphere(0.25), 1, 0.125, new Vec3(0, 0));
        for (int index = 1; index < count; index++) {
            Vec3 position = gridPosition(index - 1, 2);
            PhysicalComponent leaf = body(state, new Sphere(0.25), 1, 0.125, position);
            connect(state, hub, new Vec3(position.x * 0.5, position.y * 0.5), leaf, new Vec3(-position.x * 0.5, -position.y * 0.5));
        }
    }

    private static void createTouching(GameState state, int count) {
        for (int index = 0; index < count; index++) {
            PhysicalComponent body = body(state, new Box(0.5, 0.5, 0.5), 1, 1, new Vec3(index, 0));
            state.construction.registerForCollision(body);
        }
    }

    private static void createFreeThrust(GameState state, int count, List<ForceComponent> forces) {
        for (int index = 0; index < count; index++) {
            ForceComponent thruster = state.construction.createForceComponent(state.universe.getID(), new Sphere(0.25), 2, new Vec3(0, 0), new Sphere(0.25).massProperties(2).inertia(),
                    new Vec3(0.1, 0), new Vec3(0, 1), 10);
            thruster.setPosition(gridPosition(index, 20));
            thruster.setThrottle(1);
            state.construction.registerForPhysics(thruster);
            forces.add(thruster);
        }
    }

    private static void createThrust(GameState state, int count, List<ForceComponent> forces) {
        Box beamShape = new Box(4, 0.5, 0.5);
        Box thrusterShape = new Box(0.5, 0.625, 0.5);
        int remaining = count;
        int craft = 0;
        while (remaining > 0) {
            double x = craft * 20d;
            PhysicalComponent beam = body(state, beamShape, 800, 1080, new Vec3(x, 0));
            state.construction.registerForCollision(beam);
            remaining--;
            int thrusters = Math.min(2, remaining);
            for (int side = 0; side < thrusters; side++) {
                double offset = side == 0 ? -3 : 3;
                ForceComponent thruster = state.construction.createForceComponent(beam.getID(), thrusterShape, 100, new Vec3(0, 0), thrusterShape.massProperties(100).inertia(),
                        new Vec3(0, 0), new Vec3(0, 1), 4000);
                thruster.setPosition(new Vec3(offset, -1.125));
                thruster.setThrottle(1);
                state.construction.registerForPhysics(thruster);
                state.construction.registerForCollision(thruster);
                connect(state, beam, new Vec3(offset - 0.25, -0.5), thruster, new Vec3(-0.25, 0.625));
                connect(state, beam, new Vec3(offset + 0.25, -0.5), thruster, new Vec3(0.25, 0.625));
                connect(state, beam, new Vec3(offset, -0.5, 0.25), thruster, new Vec3(0, 0.625, 0.25));
                forces.add(thruster);
                remaining--;
            }
            craft++;
        }
    }

    private static PhysicalComponent body(GameState state, com.angellight.spacegame.geometry.Geometry geometry, double mass, double moment, Vec3 position) {
        PhysicalComponent body = state.construction.createPhysicalComponent(geometry, mass, new Vec3(0, 0), geometry.massProperties(mass).inertia());
        body.setPosition(position);
        state.construction.registerForPhysics(body);
        return body;
    }

    private static PointConnection connect(GameState state, PhysicalComponent first, Vec3 firstPoint, PhysicalComponent second, Vec3 secondPoint) {
        return state.construction.createConnection(first.getID(), second.getID(), firstPoint, secondPoint, Double.MAX_VALUE);
    }

    private static Vec3 gridPosition(int index, double spacing) {
        int columns = 100;
        return new Vec3(index % columns * spacing, index / columns * spacing);
    }

    static double maximumConnectionError(GameState state) {
        double maximum = 0;
        for (com.angellight.spacegame.construction.Connection storedConnection : state.construction.getConnections()) {
            PointConnection connection = (PointConnection) storedConnection;
            var first = state.construction.getComponent(connection.getFirstComponentID());
            var second = state.construction.getComponent(connection.getSecondComponentID());
            Vec3 secondPoint = ReferenceFrameTransform.transformPosition(second, first, connection.getSecondAttachmentPoint(), state.identities);
            Vec3 firstPoint = connection.getFirstAttachmentPoint();
            maximum = Math.max(maximum, Math.sqrt(Math.pow(secondPoint.x - firstPoint.x, 2) + Math.pow(secondPoint.y - firstPoint.y, 2) + Math.pow(secondPoint.z - firstPoint.z, 2)));
        }
        return maximum;
    }

    enum Workload {
        SPARSE("sparse", 5000),
        CHAIN("chain", 1000),
        BRANCH("branch", 500),
        TOUCHING("touching", 500),
        SUSTAINED_THRUST("sustained_thrust", 5000),
        CONNECTED_THRUST_TOUCHING("connected_thrust_touching", 500);

        final String label;
        final int maximumCount;

        Workload(String label, int maximumCount) {
            this.label = label;
            this.maximumCount = maximumCount;
        }
    }

    record Fixture(GameState state, List<ForceComponent> forces) { }
    private record Result(double medianMillisecondsPerStep, double maximumConnectionError, double maximumContactPenetration, int lastStepContacts) { }
}
