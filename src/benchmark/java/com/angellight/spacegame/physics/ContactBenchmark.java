package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.Map;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Exercises identical contact scenarios through the production simulation before and after solver changes. */
public final class ContactBenchmark {
    private ContactBenchmark() { }

    public static void main(String[] args) {
        int repeats = args.length == 0 ? 15 : Integer.parseInt(args[0]);
        for (int i = 0; i < 6; i++) run("elastic", 0.001);
        System.out.println("case dt elapsed_ms_per_sim_s thread_cpu_ms_per_sim_s momentum_error energy_residual_J speedOrTransfer compression_m failures checks events analytical numerical rejected");
        for (String scenario : new String[] {"sparse", "rigid-rest", "elastic", "damped", "graze", "rest", "limit", "failure", "opposing", "triple", "rotation-only", "compliant-box", "starter-rest"}) {
            if (args.length > 1 && !scenario.equals(args[1])) {
                continue;
            }
            boolean desktop = scenario.equals("sparse") || scenario.equals("rigid-rest") || scenario.equals("starter-rest");
            double[] steps = desktop ? new double[] {1.0 / 240000, 0.0002, 0.001, 0.008} : new double[] {0.0002, 0.001, 0.008, 0.06};
            for (double dt : steps) {
                if (scenario.equals("sparse") && dt == 0.06) {
                    continue;
                }
                run(scenario, dt);
                Sample sample = null;
                long wall = 0;
                long cpu = 0;
                int runs = 0;
                while (runs < repeats || (wall < 120_000_000L && runs < 1600)) {
                    sample = run(scenario, dt);
                    wall += sample.wall();
                    cpu += sample.cpu();
                    runs++;
                }
                var work = sample.work();
                System.out.printf(Locale.ROOT, "%s %.6g %.6g %.6g %.9g %.9g %.9g %.9g %d %d %d %d %d %d%n", scenario, sample.dt(), wall / 1e6 / runs / sample.duration(), cpu / 1e6 / runs / sample.duration(), sample.momentumError(), sample.energyResidual(), sample.speed(), sample.compression(), sample.failures(), work.trajectoryChecks(), work.events(), work.analyticalSegments(), work.numericalSegments(), work.rejectedSegments());
            }
        }
    }

    private static Sample run(String scenario, double dt) {
        boolean sparse = scenario.equals("sparse");
        boolean starter = scenario.equals("starter-rest");
        GameState state;
        if (starter) {
            state = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        }
        else {
            state = GameInitializer.createWorld(sparse ? SimulationEnvironment.SOLAR_SYSTEM : SimulationEnvironment.EMPTY_SPACE);
        }
        PhysicalBody first = null;
        PhysicalBody second = null;
        double duration = 0.24;
        if (starter) {
            first = state.physics.bodies.get(0);
            second = state.getFirstPlayer().spacecraft().physicalBody;
            double reach = second.getCollider().getGeometry().support(-1, 0) + second.getCenterOfMass().x();
            second.setPosition(first.getCollider().getRadius() + reach, 0);
            second.getHeadingRef().setAngle(0);
            second.setAngularVelocity(first.getAngularVelocity());
            second.setVelocity(0, first.getAngularVelocity() * (first.getCollider().getRadius() + reach));
            duration = 0.06;
        } else if (sparse) {
            duration = 2400 * dt;
        } else {
            var soft = new CollisionMaterial(1000, 0, 0.25, false, 1);
            var rigid = new CollisionMaterial(0, 0, 0, false, 1);
            switch (scenario) {
                case "elastic", "damped" -> {
                    CollisionMaterial material = scenario.equals("damped") ? new CollisionMaterial(1000, 10, 0.25, false, 1) : soft;
                    first = body(state, 1, -2.01, 0, material);
                    second = body(state, 2, 0, 0, rigid);
                    first.setVelocity(1, 0);
                }
                case "graze" -> {
                    first = body(state, 1, -3, 1.9, soft);
                    second = body(state, 1, 0, 0, rigid);
                    first.setVelocity(100, 0);
                    duration = 0.06;
                }
                case "rest", "rigid-rest" -> {
                    first = body(state, 4 / Constants.GravitationalConstant, 0, 0, CollisionMaterial.RIGID);
                    second = body(state, 1, 2, 0, scenario.equals("rest") ? new CollisionMaterial(1000, 2, 0.25, false, 0) : CollisionMaterial.RIGID);
                    duration = scenario.equals("rest") ? 1.2 : Math.max(0.06, dt);
                }
                case "limit", "failure" -> {
                    boolean breakable = scenario.equals("failure");
                    first = body(state, 2, -2, 0, new CollisionMaterial(1000, 0, 0.125, breakable, 0.5));
                    second = body(state, 1, 2, 0, CollisionMaterial.RIGID);
                    first.setVelocity(300, 0);
                    second.setVelocity(-100, 0);
                }
                case "opposing" -> {
                    first = body(state, 1, 0, 0, soft);
                    second = body(state, 1, 1.75, 0, soft);
                    body(state, 1, -1.75, 0, soft);
                }
                case "triple" -> {
                    first = body(state, 1, 0, 0, rigid);
                    second = body(state, 1, 3, 0, rigid);
                    second.setVelocity(-10, 0);
                    body(state, 1, -3, 0, rigid).setVelocity(10, 0);
                }
                case "rotation-only" -> {
                    first = body(state, 2, 0, 0, rigid, new OrientedBox(2, 0.1));
                    second = body(state, 2, 0, 1.6, rigid, new Circle(0.25));
                    first.setAngularVelocity(2 * Math.PI);
                    duration = 0.6;
                }
                case "compliant-box" -> {
                    first = body(state, 2, 0, 0, soft, new OrientedBox(1, 0.5));
                    second = body(state, 1, 1.5, 0.55, rigid, new OrientedBox(0.2, 0.25));
                    first.setVelocity(1, 0);
                    duration = 0.6;
                }
                default -> throw new IllegalArgumentException(scenario);
            }
        }
        GameSimulation simulation = new GameSimulation(state);
        if (!sparse) {
            simulation.enableCollisionDiagnostics();
        }
        double px = momentum(state, true);
        double py = momentum(state, false);
        double initial = energy(state, simulation);
        int steps = Math.max(1, (int) Math.round(duration / dt));
        long startCpu = cpu();
        long startWall = System.nanoTime();
        simulation.advance(duration, steps, Map.of());
        long wall = System.nanoTime() - startWall;
        long cpu = cpu() - startCpu;
        var diagnostics = simulation.collisionDiagnostics();
        double lost = 0;
        for (var entry : diagnostics.entrySet()) {
            for (var contact : entry.getValue().contacts()) {
                if (entry.getKey() < contact.otherBodyId()) {
                    lost += contact.dampingLoss().orElse(0) + contact.frictionLoss().orElse(0) + contact.rigidNormalLoss().orElse(0);
                }
            }
        }
        double compression = 0;
        double speed = 0;
        if (!sparse) {
            var firstVelocity = first.getVelocity();
            var secondVelocity = second.getVelocity();
            speed = Math.hypot(secondVelocity.x - firstVelocity.x, secondVelocity.y - firstVelocity.y);
            if (starter) {
                var a = first.getPosition();
                var b = second.getPosition();
                speed = Math.hypot(secondVelocity.x - firstVelocity.x + first.getAngularVelocity() * (b.y - a.y), secondVelocity.y - firstVelocity.y - first.getAngularVelocity() * (b.x - a.x));
            }
            if (scenario.equals("graze")) {
                speed = Math.hypot(secondVelocity.x, secondVelocity.y);
            }
            if (scenario.equals("opposing") || scenario.equals("triple")) {
                speed = Math.hypot(firstVelocity.x, firstVelocity.y);
            }
            var collision = diagnostics.get(first.getID());
            if (collision != null) {
                for (var contact : collision.contacts()) {
                if (contact.active() && contact.otherBodyId() == second.getID()) {
                    compression = contact.compression() + contact.otherCompression();
                }
            }
            }
        }
        double residual = energy(state, simulation) + lost - initial;
        double momentumError = Math.hypot(momentum(state, true) - px, momentum(state, false) - py);
        if (sparse) {
            double scale = 0;
            for (var body : state.physics.bodies) {
                var v = body.getVelocity();
                scale += body.getMass() * Math.hypot(v.x, v.y);
            }
            momentumError /= Math.max(1, scale);
            residual /= Math.max(1, Math.abs(initial));
        }
        return new Sample(duration, duration / steps, wall, cpu, momentumError, residual, speed, compression, simulation.drainMaterialFailures().size(), simulation.collisionWork());
    }

    private static long cpu() {
        var meter = ManagementFactory.getThreadMXBean();
        return meter.isCurrentThreadCpuTimeSupported() && meter.isThreadCpuTimeEnabled() ? meter.getCurrentThreadCpuTime() : 0;
    }

    private static PhysicalBody body(GameState state, double mass, double x, double y, CollisionMaterial material) {
        PhysicalBody body = new PhysicalBody(state.identification, mass);
        CircleCollider circle = new CircleCollider(1, 0, 0);
        circle.setMaterial(material);
        body.setCollider(circle);
        body.setPosition(x, y);
        state.physics.bodies.add(body);
        return body;
    }

    private static PhysicalBody body(GameState state, double mass, double x, double y, CollisionMaterial material, Geometry geometry) {
        var body = new PhysicalBody(state.identification, mass);
        var collider = new Collider(geometry, 0, 0);
        collider.setMaterial(material);
        body.setCollider(collider);
        body.setMassGeometry(geometry);
        body.setPosition(x, y);
        state.physics.bodies.add(body);
        return body;
    }

    private static double momentum(GameState state, boolean xAxis) {
        double sum = 0;
        for (PhysicalBody body : state.physics.bodies) {
            var v = body.getVelocity();
            sum += body.getMass() * (xAxis ? v.x : v.y);
        }
        return sum;
    }

    private static double energy(GameState state, GameSimulation simulation) {
        double sum = 0;
        for (int i = 0; i < state.physics.bodies.size(); i++) {
            var a = state.physics.bodies.get(i);
            var v = a.getVelocity();
            sum += 0.5 * a.getMass() * (v.x * v.x + v.y * v.y);
            sum += 0.5 * a.getMomentOfInertia() * a.getAngularVelocity() * a.getAngularVelocity();
            for (int j = i + 1; j < state.physics.bodies.size(); j++) {
                var b = state.physics.bodies.get(j);
                var pa = a.getPosition();
                var pb = b.getPosition();
                double distance = Math.hypot(pa.x - pb.x, pa.y - pb.y);
                if (distance != 0) {
                    sum -= Constants.GravitationalConstant * a.getGravitationalMass() * b.getGravitationalMass() / distance;
                }
            }
        }
        for (var snapshot : simulation.collisionDiagnostics().values()) sum += snapshot.elasticEnergy().orElse(0);
        return sum;
    }

    private record Sample(double duration, double dt, long wall, long cpu, double momentumError, double energyResidual, double speed, double compression, int failures, CollisionSolver.Work work) { }
}
