package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.lang.management.ManagementFactory;
import java.util.Map;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

/** Benchmarks the production Moon and starter spacecraft contact at nearby timestep sizes. */
public final class MoonShipImpactBenchmark {
    private static final double SURFACE_ANGLE = 0.7;
    private static final double HEADING_OFFSET = 1.00468;
    private static final double SHIP_OMEGA = 20.99483645;
    private static final double CLOSING_SPEED = 203.418;
    private static final double DEPTH = 0.0435848961;
    private static final double TANGENT_SPEED = 2.87180586e-6;

    private MoonShipImpactBenchmark() { }

    public static void main(String[] args) {
        int repeats = args.length == 0 ? 300 : Integer.parseInt(args[0]);
        if (repeats < 1) {
            throw new IllegalArgumentException("repeat count must be positive");
        }
        double[] intervals = {1.0 / 4800, 1.0 / 2400, 1.0 / 1200, 1.0 / 600};
        System.out.println("interval_s samples wall_ns_per_step cpu_ns_per_step trajectory_checks impact_events integration_segments constraint_iterations friction_iterations convergence_failures search_limit_hits");
        for (double interval : intervals) {
            for (int i = 0; i < 30; i++) run(interval);
            long wallNanos = 0;
            long cpuNanos = 0;
            RigidCollisionAdvancer.Work lastWork = null;
            for (int i = 0; i < repeats; i++) {
                Sample sample = run(interval);
                wallNanos += sample.wallNanos();
                cpuNanos += sample.cpuNanos();
                lastWork = sample.work();
            }
            System.out.printf(java.util.Locale.ROOT, "%.9g %d %d %d %d %d %d %d %d %d %d%n", interval, repeats, wallNanos / repeats, cpuNanos / repeats, lastWork.trajectoryChecks(), lastWork.impactEvents(), lastWork.integrationSegments(), lastWork.constraintIterations(), lastWork.frictionIterations(), lastWork.convergenceFailures(), lastWork.searchLimitHits());
        }
    }

    private static Sample run(double interval) {
        Fixture fixture = fixture(interval);
        long cpuStart = cpuNanos();
        long wallStart = System.nanoTime();
        fixture.simulation().advance(interval, 1, Map.of(fixture.state().getFirstPlayer().id(), intent(fixture.ship())));
        long wallNanos = System.nanoTime() - wallStart;
        long cpuNanos = cpuNanos() - cpuStart;
        return new Sample(wallNanos, cpuNanos, fixture.simulation().rigidCollisionWork());
    }

    private static Fixture fixture(double interval) {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody moon = null;
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.MOON) {
                    moon = body;
                }
            }
        }
        if (moon == null) {
            throw new IllegalStateException("Solar system has no Moon fixture");
        }
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        PhysicalBody moonBody = moon.physicalBody;
        PhysicalBody shipBody = ship.physicalBody;
        moonBody.getCollider().setFriction(0.6, 0.4);
        shipBody.getCollider().setFriction(0.6, 0.4);
        Vec2 moonPosition = moonBody.getPosition();
        Vec2 moonVelocity = moonBody.getVelocity();
        double heading = SURFACE_ANGLE + HEADING_OFFSET;
        shipBody.setHeading(new Angle2D(heading));
        shipBody.setAngularVelocity(SHIP_OMEGA);
        Geometry moonGeometry = moonBody.getCollider().getGeometry();
        Geometry shipGeometry = shipBody.getCollider().getGeometry();
        double distance = distanceForDepth(moonGeometry, shipGeometry, heading, SURFACE_ANGLE, DEPTH);
        double nx = Math.cos(SURFACE_ANGLE);
        double ny = Math.sin(SURFACE_ANGLE);
        shipBody.setPosition(moonPosition.x + distance * nx, moonPosition.y + distance * ny);
        ContactGeometry contact = contactGeometry(moonBody, shipBody);
        double contactAx = -moonBody.getAngularVelocity() * contact.pointAY();
        double contactAy = moonBody.getAngularVelocity() * contact.pointAX();
        double contactBx = -shipBody.getAngularVelocity() * contact.pointBY();
        double contactBy = shipBody.getAngularVelocity() * contact.pointBX();
        double relativeX = -CLOSING_SPEED * contact.nx() - TANGENT_SPEED * contact.ny();
        double relativeY = -CLOSING_SPEED * contact.ny() + TANGENT_SPEED * contact.nx();
        shipBody.setVelocity(moonVelocity.x + relativeX + contactBx - contactAx, moonVelocity.y + relativeY + contactBy - contactAy);
        return new Fixture(state, ship, new GameSimulation(state));
    }

    private static SpaceShipIntent intent(SpaceShip ship) {
        return new SpaceShipIntent(1, ship.physicalBody.getHeading().getTheta());
    }

    private static double distanceForDepth(Geometry moon, Geometry ship, double heading, double surfaceAngle, double depth) {
        double low = 0;
        double high = moon.boundingRadius() + ship.boundingRadius() * 2;
        double nx = Math.cos(surfaceAngle);
        double ny = Math.sin(surfaceAngle);
        for (int iteration = 0; iteration < 80; iteration++) {
            double middle = (low + high) * 0.5;
            double separation = ConvexContact.separation(moon, 0, 0, 0, ship, heading, middle * nx, middle * ny);
            if (separation < -depth) {
                low = middle;
            }
            else {
                high = middle;
            }
        }
        return (low + high) * 0.5;
    }

    private static ContactGeometry contactGeometry(PhysicalBody a, PhysicalBody b) {
        PhysicalBody first = a.getID() < b.getID() ? a : b;
        PhysicalBody second = a.getID() < b.getID() ? b : a;
        RigidCollisionDetector.Contact contact = new RigidCollisionDetector().query(first, MotionTrajectory.capture(first), second, MotionTrajectory.capture(second), 0).orElseThrow();
        Vec2 firstPosition = first.getPosition();
        Vec2 secondPosition = second.getPosition();
        return new ContactGeometry(first, second, contact.normalX(), contact.normalY(), contact.pointX() - firstPosition.x, contact.pointY() - firstPosition.y, contact.pointX() - secondPosition.x, contact.pointY() - secondPosition.y);
    }

    private static long cpuNanos() {
        var bean = ManagementFactory.getThreadMXBean();
        return bean.isCurrentThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled() ? bean.getCurrentThreadCpuTime() : 0;
    }

    private record Fixture(GameState state, SpaceShip ship, GameSimulation simulation) { }
    private record ContactGeometry(PhysicalBody a, PhysicalBody b, double nx, double ny, double pointAX, double pointAY, double pointBX, double pointBY) { }
    private record Sample(long wallNanos, long cpuNanos, RigidCollisionAdvancer.Work work) { }
}
