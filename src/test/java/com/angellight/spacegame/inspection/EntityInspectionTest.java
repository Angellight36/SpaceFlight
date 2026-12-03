package com.angellight.spacegame.inspection;

import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.snapshot.*;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;

class EntityInspectionTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void defaultsToPlayerAndNearestCelestialWhileSupportingEveryIndependentPair() {
        Scene scene = new Scene(SimulationEnvironment.SOLAR_SYSTEM);
        scene.loop.step(0.01, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        EntitySnapshot player = scene.loop.getPlayerSnapshot();
        EntitySnapshot planet = celestial(scene, CelestialBody.Kind.PLANET);
        EntitySnapshot moon = celestial(scene, CelestialBody.Kind.MOON);
        EntitySnapshot star = celestial(scene, CelestialBody.Kind.STAR);
        assertEquals(player.identity(), scene.inspection.get().identity());
        assertEquals(planet.identity(), relative(scene).reference().orElseThrow().identity());
        for (EntitySnapshot observed : scene.inspection.getEntities()) {
            for (EntitySnapshot reference : scene.inspection.getEntities()) {
                scene.inspection.observe(observed.identity().id());
                scene.inspection.relativeTo(reference.identity().id());
                EntitySnapshot result = scene.inspection.get();
                InspectionSnapshot state = relative(scene);
                assertSame(observed.physics(), result.physics());
                assertEquals(reference.identity(), state.reference().orElseThrow().identity());
                assertDifference(observed.physics().position(), reference.physics().position(), state.position());
                assertDifference(observed.physics().velocity(), reference.physics().velocity(), state.velocity());
                assertDifference(observed.physics().acceleration(), reference.physics().acceleration(), state.acceleration());
                assertEquals(observed.identity().id() != reference.identity().id(), result.inspectedOrbit().isPresent());
            }
        }
        scene.inspection.observe(planet.identity().id());
        scene.inspection.relativeTo(star.identity().id());
        assertEquals(star.identity(), scene.inspection.get().inspectedOrbit().orElseThrow().reference().identity());
        scene.inspection.observe(moon.identity().id());
        scene.inspection.relativeTo(planet.identity().id());
        assertEquals(planet.identity(), scene.inspection.get().inspectedOrbit().orElseThrow().reference().identity());
    }

    @Test
    void universeAndSelfReferenceHaveRelativeReadingsWithoutAnInventedOrbit() {
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            Scene scene = new Scene(environment);
            scene.inspection.relativeToUniverse();
            EntitySnapshot universe = scene.inspection.get();
            InspectionSnapshot state = relative(scene);
            assertEquals(universe.physics().position(), state.position());
            assertEquals(universe.physics().velocity(), state.velocity());
            assertEquals(universe.physics().acceleration(), state.acceleration());
            assertTrue(state.reference().isEmpty());
            assertTrue(universe.inspectedOrbit().isEmpty());
            assertTrue(state.surfaceSeparation().isEmpty());
            scene.inspection.relativeTo(universe.identity().id());
            EntitySnapshot self = scene.inspection.get();
            assertEquals(SnapshotVector.ZERO, relative(scene).position());
            assertEquals(SnapshotVector.ZERO, relative(scene).velocity());
            assertEquals(SnapshotVector.ZERO, relative(scene).acceleration());
            assertTrue(self.inspectedOrbit().isEmpty());
            assertTrue(relative(scene).surfaceSeparation().isEmpty());
            scene.inspection.relativeToNearest();
            assertEquals(environment != SimulationEnvironment.EMPTY_SPACE, scene.inspection.get().inspectedOrbit().isPresent());
        }
    }

    @Test
    void inspectionUsesOneFrozenPublicationEvenIfLiveBodiesChangeBetweenSelections() {
        Scene scene = new Scene(SimulationEnvironment.SINGLE_PLANET);
        EntitySnapshot first = scene.inspection.get();
        InspectionSnapshot initial = relative(scene);
        scene.loop.getPlayer().physicalBody.setPosition(1e12, -1e12);
        scene.loop.getPlayer().physicalBody.setVelocity(30, -40);
        scene.loop.getNearestCelestialBody().physicalBody.setAcceleration(99, 88);
        assertSame(first, scene.inspection.get());
        scene.inspection.relativeToUniverse();
        assertEquals(first.physics().position(), relative(scene).position());
        scene.inspection.relativeToNearest();
        assertEquals(initial, relative(scene));
        scene.loop.step(0.01, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        EntitySnapshot next = scene.inspection.get();
        assertNotSame(first, next);
        assertEquals(1, next.context().update());
        assertEquals(0, first.context().update());
        assertNotEquals(initial.position(), relative(scene).position());
        assertSame(next, scene.inspection.get(), "No repeated derivation during multiple paints of the same update");
        assertEquals(next.physics().position().x() - relative(scene).reference().orElseThrow().physics().position().x(), relative(scene).position().x());
    }

    @Test
    void selectionDoesNotChangeCameraPlayerControlsOrPhysicsResults() {
        Scene inspected = new Scene(SimulationEnvironment.SOLAR_SYSTEM);
        Scene baseline = new Scene(SimulationEnvironment.SOLAR_SYSTEM);
        Camera camera = new Camera(inspected.visuals, new WorldScale(0.025));
        var target = camera.getFollowTarget();
        EntitySnapshot planet = celestial(inspected, CelestialBody.Kind.PLANET);
        EntitySnapshot star = celestial(inspected, CelestialBody.Kind.STAR);
        inspected.inspection.observe(planet.identity().id());
        inspected.inspection.relativeTo(star.identity().id());
        inspected.inspection.get();
        assertSame(target, camera.getFollowTarget());
        assertEquals(0.025, camera.getWorldScale().getPixelsPerWorldUnit());
        MouseInput mouse = new MouseInput(false, 0, 0, Set.of());
        for (int step = 0; step < 10; step++) {
            inspected.loop.step(1d / 240, new KeyboardState(), mouse);
            inspected.inspection.get();
            baseline.loop.step(1d / 240, new KeyboardState(), mouse);
        }
        assertSame(inspected.loop.getPlayer(), inspected.controls.player);
        for (int i = 0; i < inspected.registry.bodies.size(); i++) {
            PhysicsSnapshot actual = inspected.loop.getEntitySnapshot(inspected.registry.bodies.get(i)).orElseThrow().physics();
            PhysicsSnapshot expected = baseline.loop.getEntitySnapshot(baseline.registry.bodies.get(i)).orElseThrow().physics();
            assertEquals(expected, actual);
        }
        assertSame(target, camera.getFollowTarget());
        camera.nextTarget();
        assertEquals(planet.identity(), inspected.inspection.get().identity());
        assertEquals(star.identity(), relative(inspected).reference().orElseThrow().identity());
    }

    @Test
    void addedBareBodiesAreSelectableAndRemovedSelectionsFallBackGracefully() {
        Scene scene = new Scene(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody body = new PhysicalBody(scene.registry.getIdentification(), 2);
        body.setPosition(1e6, 0);
        scene.registry.bodies.add(body);
        scene.loop.step(0.01, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        EntitySnapshot added = scene.loop.getEntitySnapshot(body).orElseThrow();
        scene.inspection.observe(added.identity().id());
        scene.inspection.relativeTo(scene.loop.getPlayerSnapshot().identity().id());
        assertEquals(added.identity(), scene.inspection.get().identity());
        assertTrue(scene.inspection.get().inspectedOrbit().isPresent());
        MutableSource source = new MutableSource(scene.loop.getEntitySnapshots());
        EntityInspection independent = new EntityInspection(source, scene.loop.getPlayerSnapshot().identity());
        independent.observe(added.identity().id());
        independent.relativeTo(added.identity().id());
        source.values = List.of(scene.loop.getPlayerSnapshot());
        assertEquals(scene.loop.getPlayerSnapshot().identity(), independent.get().identity());
        assertEquals(EntityInspection.ReferenceMode.AUTOMATIC, independent.getReferenceMode());
        source.values = List.of();
        assertNull(independent.get());
    }

    @Test
    void frozenRelativeStateRetainsSmallOffsetsAndAccelerationAtLargeCoordinates() {
        PhysicsRegistry registry = new PhysicsRegistry(TEST_IDS);
        PhysicalBody reference = new PhysicalBody(TEST_IDS, 10);
        PhysicalBody observed = new PhysicalBody(TEST_IDS, 2);
        reference.setPosition(1e12, -1e12);
        reference.setVelocity(844.4, 20);
        reference.setAcceleration(2, 3);
        observed.setPosition(1e12 + 0.125, -1e12 - 0.25);
        observed.setVelocity(844.525, 19.75);
        observed.setAcceleration(2.5, 2.25);
        registry.bodies.add(reference);
        registry.bodies.add(observed);
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(registry, new Universe(TEST_IDS), null, SnapshotVector.ZERO, new SnapshotContext(1, 0.1, 1, "test"));
        EntityIdentity observedId = generator.snapshotOf(observed).orElseThrow().identity();
        EntityIdentity referenceId = generator.snapshotOf(reference).orElseThrow().identity();
        EntityInspection inspection = new EntityInspection(new MutableSource(generator.snapshots()), observedId);
        inspection.relativeTo(referenceId.id());
        InspectionSnapshot state = inspection.get().component(InspectionSnapshot.class).orElseThrow();
        assertEquals(new SnapshotVector(0.125, -0.25), state.position());
        assertEquals(new SnapshotVector(0.125, -0.25), state.velocity());
        assertEquals(new SnapshotVector(0.5, -0.75), state.acceleration());
        reference.setPosition(0, 0);
        reference.setVelocity(0, 0);
        reference.setAcceleration(0, 0);
        assertEquals(state, inspection.get().component(InspectionSnapshot.class).orElseThrow());
    }

    @Test
    void mixingUpdatesIsRejectedRatherThanDerivingInconsistentRelativeData() {
        Scene scene = new Scene(SimulationEnvironment.SINGLE_PLANET);
        EntitySnapshot old = scene.loop.getPlayerSnapshot();
        scene.loop.step(0.01, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        List<EntitySnapshot> mixed = new ArrayList<>(scene.loop.getEntitySnapshots());
        mixed.set(mixed.size() - 1, old);
        assertThrows(IllegalArgumentException.class, new ConstructInspection(new MutableSource(mixed), old.identity()));
    }

    private static InspectionSnapshot relative(Scene scene) {
        return scene.inspection.get().component(InspectionSnapshot.class).orElseThrow();
    }

    private static EntitySnapshot celestial(Scene scene, CelestialBody.Kind kind) {
        for (EntitySnapshot entity : scene.inspection.getEntities()) {
            if (entity.component(CelestialSnapshot.class).isPresent() && entity.component(CelestialSnapshot.class).get().kind() == kind) return entity;
        }
        throw new AssertionError("Missing " + kind);
    }

    private static void assertDifference(SnapshotVector observed, SnapshotVector reference, SnapshotVector actual) {
        assertEquals(observed.x() - reference.x(), actual.x());
        assertEquals(observed.y() - reference.y(), actual.y());
    }

    private static final class MutableSource implements Supplier<List<EntitySnapshot>> {
        private List<EntitySnapshot> values;
        private MutableSource(List<EntitySnapshot> values) { this.values = values; }
        @Override public List<EntitySnapshot> get() { return values; }
    }

    private static final class ConstructInspection implements Executable {
        private final MutableSource source;
        private final EntityIdentity identity;
        private ConstructInspection(MutableSource source, EntityIdentity identity) { this.source = source; this.identity = identity; }
        @Override public void execute() { new EntityInspection(source, identity); }
    }

    private static final class FixedControls implements SpaceShipControls {
        private SpaceShipView player;
        @Override public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) {
            player = ship;
            return new SpaceShipIntent(new Vec2(1, 0.5), new Vec2(0.2, -0.1));
        }
    }

    private static final class Scene {
        private final PhysicsRegistry registry = new PhysicsRegistry(new IDGenerator());
        private final RenderableRegistry visuals = new RenderableRegistry();
        private final FixedControls controls = new FixedControls();
        private final GameLoop loop;
        private final EntityInspection inspection;
        private Scene(SimulationEnvironment environment) {
            loop = new GameLoop(new GameStateProvider(GameInitializer.create(registry.getIdentification(), registry, environment)), 1, visuals, new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
            inspection = new EntityInspection(loop);
        }
    }
}
