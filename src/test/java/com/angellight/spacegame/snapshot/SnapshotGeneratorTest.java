package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.orbit.OrbitType;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

class SnapshotGeneratorTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void snapshotsDefensivelyCopyAllStateAndKeepHistoricalReferencesFrozen() {
        Fixture f = new Fixture();
        f.player.physicalBody.setPosition(110.5, 0);
        f.player.physicalBody.setVelocity(3, 4);
        f.player.physicalBody.setMomentOfInertia(2);
        f.player.physicalBody.setAngularVelocity(3);
        f.player.physicalBody.setHeading(new Angle2D(0.25));
        f.player.physicalBody.addForce(new Vec2(2, 3), new Vec2(4, 0));
        SnapshotVector thrust = new SnapshotVector(2, 3);
        f.generator.capturePreparedForces(f.registry);
        f.player.physicalBody.clearForces();
        EntitySnapshot first = f.publish(thrust, 1);
        PhysicsSnapshot physics = first.physics();
        assertEquals(new SnapshotVector(2, 3), physics.appliedForce());
        assertEquals(12, physics.torque());
        assertEquals(new SnapshotVector(3, 4), physics.momentum());
        assertEquals(6, physics.angularMomentum());
        assertEquals(0.25, physics.heading(), 1e-15);
        f.player.physicalBody.getPositionRef().x = 1000;
        f.player.physicalBody.getVelocityRef().y = 99;
        f.player.physicalBody.getHeadingRef().addAngle(1);
        f.planet.physicalBody.setPosition(400, 500);
        f.planet.physicalBody.getCollider().setRadius(999);
        f.publish(SnapshotVector.ZERO, 2);
        assertEquals(new SnapshotVector(110.5, 0), physics.position());
        assertEquals(new SnapshotVector(3, 4), physics.velocity());
        assertEquals(0.25, physics.heading(), 1e-15);
        assertEquals(SnapshotVector.ZERO, first.nearestOrbit().orElseThrow().reference().physics().position());
        assertEquals(100, first.nearestOrbit().orElseThrow().reference().surfaceRadius());
        assertEquals(thrust, first.component(ShipSnapshot.class).orElseThrow().appliedThrust());
        assertThrows(UnsupportedOperationException.class, new ClearComponents(first));
        assertThrows(UnsupportedOperationException.class, new ClearOrbits(first));
        assertEquals(1, first.context().update());
    }

    @Test
    void entityCompositionCopiesContainersAndSupportsAdditionalImmutableComponents() {
        EntitySnapshot original = new Fixture().publish(SnapshotVector.ZERO, 1);
        Map<Class<? extends SnapshotComponent>, SnapshotComponent> parts = new HashMap<>(original.components());
        parts.put(Temperature.class, new Temperature(300));
        EntitySnapshot expanded = new EntitySnapshot(original.identity(), original.context(), parts, original.orbits());
        parts.clear();
        assertEquals(300, expanded.component(Temperature.class).orElseThrow().kelvin());
        assertEquals(original.physics(), expanded.physics());
    }

    @Test
    void everyEntityGetsMultipleFrozenReferencesWithStableIdentityAndSurfaceOrdering() {
        Fixture f = new Fixture();
        CelestialBody large = BodyFactory.forSystem(f.system.getIdentification(), f.system).star().mass(1e15).radius(999).position(1000, 0).spawn();
        f.player.physicalBody.setPosition(0, 0);
        EntitySnapshot first = f.publish(SnapshotVector.ZERO, 1);
        assertEquals(2, first.orbits().size());
        assertEquals(100, first.nearestOrbit().orElseThrow().reference().surfaceRadius());
        f.player.physicalBody.setPosition(110, 0);
        EntitySnapshot next = f.publish(SnapshotVector.ZERO, 2);
        assertEquals(first.identity(), next.identity());
        assertEquals(999, next.nearestOrbit().orElseThrow().reference().surfaceRadius());
        assertEquals(1, f.generator.snapshotOf(large.physicalBody).orElseThrow().orbits().size());
        for (EntitySnapshot entity : f.generator.snapshots()) assertSame(next.context(), entity.context());
    }

    @Test
    void relativeVelocityAndColliderGapRemainAccurateAtLargeCoordinates() {
        Fixture f = new Fixture();
        f.planet.physicalBody.setPosition(1e12, -1e12);
        f.player.physicalBody.setPosition(1e12 + 100.5, -1e12);
        f.planet.physicalBody.setVelocity(844.4, 20);
        f.player.physicalBody.setVelocity(844.525, 19.75);
        OrbitSnapshot orbit = f.publish(SnapshotVector.ZERO, 1).nearestOrbit().orElseThrow();
        assertEquals(new SnapshotVector(0.125, -0.25), orbit.prediction().relativeVelocity());
        assertEquals(0, orbit.surfaceSeparation().orElseThrow());
        f.player.physicalBody.setPosition(1e12 + 100.375, -1e12);
        assertEquals(-0.125, f.publish(SnapshotVector.ZERO, 2).nearestOrbit().orElseThrow().surfaceSeparation().orElseThrow());
        f.player.physicalBody.setCollider(null);
        assertTrue(f.publish(SnapshotVector.ZERO, 3).nearestOrbit().orElseThrow().surfaceSeparation().isEmpty());
    }

    @Test
    void orbitPredictionUsesInertialRelativeVelocityWhileInspectionUsesRotatingSurfaceVelocity() {
        Fixture f = new Fixture();
        f.planet.physicalBody.setPosition(0, 0);
        f.planet.physicalBody.setVelocity(3, -2);
        f.planet.physicalBody.setHeading(new Angle2D(Math.PI / 2));
        f.planet.physicalBody.setAngularVelocity(0.2);
        double radius = 100;
        double speed = Math.sqrt(Constants.GravitationalConstant * (f.planet.physicalBody.getMass() + f.player.physicalBody.getMass()) / radius);
        f.player.physicalBody.setPosition(0, radius);
        f.player.physicalBody.setVelocity(3 - speed, -2);
        f.player.physicalBody.setCollider(new CircleCollider(0.5));

        EntitySnapshot player = f.publish(SnapshotVector.ZERO, 1);
        OrbitSnapshot orbit = null;
        for (OrbitSnapshot candidate : player.orbits()) {
            if (candidate.reference().identity().id() == f.planet.getID()) {
                orbit = candidate;
            }
        }
        assertNotNull(orbit);
        assertEquals(radius, orbit.prediction().relativePosition().x(), 1e-12);
        assertEquals(0, orbit.prediction().relativePosition().y(), 1e-12);
        assertEquals(0, orbit.prediction().relativeVelocity().x(), 1e-12);
        assertEquals(speed, orbit.prediction().relativeVelocity().y(), 1e-12);
        assertEquals(0, orbit.prediction().elements().orElseThrow().eccentricity(), 1e-12);

        EntitySnapshot inspected = SnapshotGenerator.inspect(player, orbit.reference());
        assertEquals(0, inspected.component(InspectionSnapshot.class).orElseThrow().velocity().x(), 1e-12);
        assertEquals(speed - 20, inspected.component(InspectionSnapshot.class).orElseThrow().velocity().y(), 1e-12);
    }

    @Test
    void relativeGravityUsesOnlyMassContractsAndEnergyUsesReducedInertialMass() {
        Fixture f = new Fixture();
        PhysicalBody exotic = new SignedGravity(2, -4);
        exotic.setPosition(10, 0);
        f.registry.bodies.add(exotic);
        f.publish(SnapshotVector.ZERO, 1);
        OrbitSnapshot orbit = f.generator.snapshotOf(exotic).orElseThrow().nearestOrbit().orElseThrow();
        double expectedMu = Constants.GravitationalConstant * -4 * f.planet.physicalBody.getMass() * (1d / 2 + 1 / f.planet.physicalBody.getMass());
        assertEquals(expectedMu, orbit.prediction().gravitationalParameter().orElseThrow(), Math.abs(expectedMu) * 1e-14);
        assertEquals(OrbitType.UNSUPPORTED, orbit.prediction().type());
        PhysicalBody neutral = new SignedGravity(2, 0);
        neutral.setPosition(10, 0);
        f.registry.bodies.add(neutral);
        f.publish(SnapshotVector.ZERO, 2);
        assertEquals(OrbitType.INERTIAL, f.generator.snapshotOf(neutral).orElseThrow().nearestOrbit().orElseThrow().prediction().type());
        f.player.physicalBody.setPosition(200, 0);
        f.player.physicalBody.setVelocity(0, 1);
        OrbitSnapshot ordinary = f.publish(SnapshotVector.ZERO, 3).nearestOrbit().orElseThrow();
        double reducedMass = f.planet.physicalBody.getMass() / (1 + f.planet.physicalBody.getMass());
        assertEquals(reducedMass * ordinary.prediction().elements().orElseThrow().specificEnergy(), ordinary.orbitalEnergy().orElseThrow(), 1e-12);
    }

    @Test
    void outerBoundaryPublishesOncePerStepIncludingPauseAndEmptySpace() {
        FixedControls controls = new FixedControls();
        GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE)), 1, new RenderableRegistry(), new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
        assertEquals(0, loop.getPlayerSnapshot().context().update());
        loop.step(0.1, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        EntitySnapshot moving = loop.getPlayerSnapshot();
        assertEquals(1, moving.context().update());
        assertEquals(0.1, moving.context().simulationSeconds());
        assertTrue(moving.orbits().isEmpty());
        assertEquals(0.5, moving.physics().appliedForce().length(), 1e-12);
        assertEquals(0.14, moving.physics().torque(), 1e-12);
        assertEquals(loop.getPlayer().physicalBody.getPositionRef().y, moving.physics().position().y());
        controls.rate = 0;
        loop.step(1, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        EntitySnapshot paused = loop.getPlayerSnapshot();
        assertEquals(2, paused.context().update());
        assertEquals(0.1, paused.context().simulationSeconds());
        assertEquals(moving.physics(), paused.physics());
    }

    private record Temperature(double kelvin) implements SnapshotComponent {
    }

    private static final class ClearComponents implements org.junit.jupiter.api.function.Executable {
        private final EntitySnapshot snapshot;
        private ClearComponents(EntitySnapshot snapshot) { this.snapshot = snapshot; }
        @Override public void execute() { snapshot.components().clear(); }
    }

    private static final class ClearOrbits implements org.junit.jupiter.api.function.Executable {
        private final EntitySnapshot snapshot;
        private ClearOrbits(EntitySnapshot snapshot) { this.snapshot = snapshot; }
        @Override public void execute() { snapshot.orbits().clear(); }
    }

    private static final class SignedGravity extends PhysicalBody {
        private final double gravitationalMass;
        private SignedGravity(double mass, double gravitationalMass) { super(TEST_IDS, mass); this.gravitationalMass = gravitationalMass; }
        @Override public double getGravitationalMass() { return gravitationalMass; }
    }

    private static final class FixedControls implements SpaceShipControls {
        private float rate = 1;
        @Override public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) { return new SpaceShipIntent(0.1, 0.5); }
        @Override public float collectTimeAcceleration(KeyboardState keyboard) { return rate; }
    }

    private static final class Fixture {
        private final PhysicsRegistry registry = new PhysicsRegistry(TEST_IDS);
        private final RenderableRegistry renderables = new RenderableRegistry();
        private final Universe universe = new Universe(TEST_IDS);
        private final StarSystem system = new StarSystem(registry.getIdentification(), registry, renderables);
        private final SnapshotGenerator generator = new SnapshotGenerator();
        private final CelestialBody planet;
        private final SpaceShip player;

        private Fixture() {
            universe.starSystems.add(system);
            planet = BodyFactory.forSystem(system.getIdentification(), system).planet().mass(1e12).radius(100).spawn();
            player = new SpaceShip(registry.getIdentification(), registry, renderables).spawn();
            player.physicalBody.setCollider(new CircleCollider(0.5));
        }

        private EntitySnapshot publish(SnapshotVector thrust, long update) {
            generator.publish(registry, universe, player, thrust, new SnapshotContext(update, update * 0.1, 1, "test"));
            return generator.snapshotOf(player.physicalBody).orElseThrow();
        }
    }
}
