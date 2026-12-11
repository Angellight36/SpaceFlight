package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.HashSet;
import java.util.Locale;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShipIntent;

/** Measures prepared normal acceleration and untraced surface drift on fixed fixtures. */
public final class ContactKinematicsProbe {
    private static final double SPIN = 2 * Math.PI / 86400;

    private ContactKinematicsProbe() { }

    public static void main(String[] args) {
        System.out.println("fixture,dt,material_normal_accel,geometric_gap_accel,gap0,gap1,gap2,material_predicted_gap1,point_b_local_y_start,point_b_local_y_end");
        probe("fixed-circles", circleFixture(new Circle(1), 0, 0, 0, 0));
        probe("spinning-circle-fixed-circle", circleFixture(new Circle(1), 2, 0, 0, 0));
        probe("spinning-circle-fixed-face", circleFixture(new OrientedBox(1, 1), 2, 0, 0, 0));
        probe("rotating-face-migration", circleFixture(new OrientedBox(1, 1), 0, 0, 0, 0.2));
        probe("corner-migration", circleFixture(new OrientedBox(1, 1), 0, 1.5, 0.3, 0));
        for (int tick : new int[] {0, 24, 55, 70, 240, 11_400}) {
            probeAtGameplayTick(tick);
        }
        System.out.println("case,subdivisions,mean_ms_tick,late_mean_ms_tick,final_gap,min_gap,max_gap,center_drift,relative_speed,relative_spin,checks,iterations,friction_iterations,corrections,first_correction_tick,segments,failures,search_caps,impacts");
        measure("warmup", 10, SPIN, true, true, 0, 10);
        for (int repeat = 0; repeat < 3; repeat++) {
            measure("rotating", 10, SPIN, true, true, 0, 60);
        }
        measure("rotating", 5, SPIN, true, true, 0, 60);
        measure("rotating", 20, SPIN, true, true, 0, 60);
        measure("rotating-angle-037", 10, SPIN, true, true, 0.37, 60);
        measure("zero-spin", 10, 0, true, true, 0, 60);
        measure("universe-frame", 10, SPIN, false, true, 0, 60);
        measure("frictionless-moving", 10, SPIN, true, false, 0, 60);
    }

    /** Replays to a known contact pose and prepares the next subdivision on that throwaway state. */
    private static void probeAtGameplayTick(int tick) {
        var config = new DeterministicPhysicsScenario.Configuration(20261207, 0, 0, 0, 0, 0, 0, SPIN, 240, 10, SpaceShipIntent.NONE);
        var scenario = DeterministicPhysicsScenario.create(config);
        scenario.advanceTicks(tick);
        scenario.ship().updateForces(SpaceShipIntent.NONE);
        scenario.state().universe.updateForces();
        new GravitySolver(scenario.state().physics).updateForces();
        probe("gameplay-tick-" + tick, scenario.state().physics);
    }

    private static PhysicsRegistry circleFixture(Geometry shape, double spin, double y, double tangentSpeed, double objectSpin) {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody support = new PhysicalBody(ids, 10);
        support.setCollider(new Collider(new Circle(2), 0, 0));
        support.setAngularVelocity(spin);
        registry.bodies.add(support);

        PhysicalBody object = new PhysicalBody(ids, 1);
        object.setCollider(new Collider(shape, 0, 0));
        double cornerX = 1 + Math.sqrt(4 - (y - 1) * (y - 1));
        object.setPosition(y > 1 ? cornerX : 3, y);
        double ny = y > 1 ? (y - 1) / 2 : 0;
        double nx = Math.sqrt(1 - ny * ny);
        object.setVelocity(-ny * tangentSpeed, nx * tangentSpeed);
        object.setAngularVelocity(objectSpin);
        object.addForce(-nx, -ny);
        support.addForce(nx, ny);
        registry.bodies.add(object);
        return registry;
    }

    /** Samples one prepared trajectory twice forward so the second difference cancels initial speed. */
    private static void probe(String name, PhysicsRegistry registry) {
        RigidContactSolver solver = new RigidContactSolver(new RigidCollisionWork());
        PhysicalBody a = registry.bodies.get(0);
        PhysicalBody b = registry.bodies.get(1);
        var persistent = new HashSet<RigidCollisionDetector.BodyPair>();
        persistent.add(new RigidCollisionDetector.BodyPair(a, b));
        try (var loads = solver.prepare(registry, persistent, 1d / 2400)) {
            var contact = new RigidCollisionDetector().contactAtCurrentState(a, b);
            MotionTrajectory ta = MotionTrajectory.capture(a);
            MotionTrajectory tb = MotionTrajectory.capture(b);
            var sa = ta.at(0);
            var sb = tb.at(0);
            double material = normalPointAcceleration(sb, contact) - normalPointAcceleration(sa, contact);
            var start = sample(a, sa, b, sb);
            double gap0 = -start.depth();
            for (double dt : new double[] {1d / 2400, 1d / 4800}) {
                var end = sample(a, ta.at(dt), b, tb.at(dt));
                double gap1 = -end.depth();
                double gap2 = -sample(a, ta.at(2 * dt), b, tb.at(2 * dt)).depth();
                double measured = (gap2 - 2 * gap1 + gap0) / (dt * dt);
                double predicted = gap0 + contact.normalSpeed() * dt + 0.5 * material * dt * dt;
                System.out.printf(Locale.ROOT, "%s,%.9g,%.9g,%.9g,%.9g,%.9g,%.9g,%.9g,%.9g,%.9g%n", name, dt, material, measured, gap0, gap1, gap2, predicted, localContactY(start, sa, sb), localContactY(end, ta.at(dt), tb.at(dt)));
            }
        }
    }

    private static double normalPointAcceleration(MotionTrajectory.State s, RigidCollisionDetector.Contact c) {
        double rx = c.pointX() - s.x();
        double ry = c.pointY() - s.y();
        double spinSquared = s.angularVelocity() * s.angularVelocity();
        double ax = s.accelerationX() - s.angularAcceleration() * ry - spinSquared * rx;
        double ay = s.accelerationY() + s.angularAcceleration() * rx - spinSquared * ry;
        return ax * c.normalX() + ay * c.normalY();
    }

    private static ConvexContact.Hit sample(PhysicalBody a, MotionTrajectory.State sa, PhysicalBody b, MotionTrajectory.State sb) {
        Point ca = a.getCenterOfMass();
        Point cb = b.getCenterOfMass();
        double dAx = Math.cos(sa.heading()) * ca.x() - Math.sin(sa.heading()) * ca.y();
        double dAy = Math.sin(sa.heading()) * ca.x() + Math.cos(sa.heading()) * ca.y();
        double dBx = Math.cos(sb.heading()) * cb.x() - Math.sin(sb.heading()) * cb.y();
        double dBy = Math.sin(sb.heading()) * cb.x() + Math.cos(sb.heading()) * cb.y();
        return ConvexContact.find(a.getCollider().getGeometry(), sa.heading(), -dAx, -dAy, b.getCollider().getGeometry(), sb.heading(), sb.x() - sa.x() - dBx, sb.y() - sa.y() - dBy);
    }

    private static double localContactY(ConvexContact.Hit hit, MotionTrajectory.State a, MotionTrajectory.State b) {
        double middle = 0.5 * (hit.planeA() + hit.planeB());
        double rx = hit.tangentX() + hit.nx() * middle - (b.x() - a.x());
        double ry = hit.tangentY() + hit.ny() * middle - (b.y() - a.y());
        return Math.cos(b.heading()) * ry - Math.sin(b.heading()) * rx;
    }

    private static void measure(String name, int subdivisions, double spin, boolean parented, boolean friction, double angle, int seconds) {
        var config = new DeterministicPhysicsScenario.Configuration(20261207, angle, 0, 0, 0, 0, 0, spin, 240, subdivisions, SpaceShipIntent.NONE, parented, friction);
        var scenario = DeterministicPhysicsScenario.create(config);
        var detector = new RigidCollisionDetector();
        PhysicalBody planet = scenario.planet();
        PhysicalBody ship = scenario.ship().physicalBody;
        ReferenceFrame surface = planet.getCoordinateFrame();
        Vec2 start = surface.getPos(ship);
        double minGap = Double.POSITIVE_INFINITY;
        double maxGap = Double.NEGATIVE_INFINITY;
        double finalGap = 0;
        int ticks = seconds * config.ticksPerSecond();
        int lateTicks = Math.min(ticks, 10 * config.ticksPerSecond());
        long nanos = 0, lateNanos = 0, checks = 0, iterations = 0, frictionIterations = 0, corrections = 0, segments = 0, failures = 0, searchCaps = 0, impacts = 0;
        int firstCorrection = -1;
        for (int tick = 0; tick < ticks; tick++) {
            long begin = System.nanoTime();
            scenario.advanceTicks(1);
            long elapsed = System.nanoTime() - begin;
            nanos += elapsed;
            if (tick >= ticks - lateTicks) {
                lateNanos += elapsed;
            }
            var work = scenario.simulation().rigidCollisionWork();
            checks += work.trajectoryChecks();
            iterations += work.constraintIterations();
            frictionIterations += work.frictionIterations();
            corrections += work.overlapCorrections();
            segments += work.integrationSegments();
            failures += work.convergenceFailures();
            searchCaps += work.searchLimitHits();
            impacts += work.impactEvents();
            if (firstCorrection < 0 && work.overlapCorrections() > 0) {
                firstCorrection = tick;
            }
            finalGap = detector.contactAtCurrentState(planet, ship).separation();
            minGap = Math.min(minGap, finalGap);
            maxGap = Math.max(maxGap, finalGap);
        }
        Vec2 end = surface.getPos(ship);
        Vec2 relV = surface.getVel(ship);
        System.out.printf(Locale.ROOT, "%s,%d,%.6f,%.6f,%.9g,%.9g,%.9g,%.9g,%.9g,%.9g,%d,%d,%d,%d,%d,%d,%d,%d,%d%n", name, subdivisions, nanos / 1e6 / ticks, lateNanos / 1e6 / lateTicks, finalGap, minGap, maxGap, Math.hypot(end.x - start.x, end.y - start.y), Math.hypot(relV.x, relV.y), ship.getAngularVelocity() - planet.getAngularVelocity(), checks, iterations, frictionIterations, corrections, firstCorrection, segments, failures, searchCaps, impacts);
    }
}
