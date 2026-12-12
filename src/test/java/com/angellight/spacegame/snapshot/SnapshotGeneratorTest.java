package com.angellight.spacegame.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.ReferenceFrame;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

class SnapshotGeneratorTest {
    @Test
    void celestialSnapshotsFreezePoseForcesAndIdentityAcrossLaterPublications() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody planet = bodyOfKind(state.universe.starSystems.iterator().next(), CelestialBody.Kind.PLANET);
        PhysicalBody physical = planet.physicalBody;
        physical.setPosition(110.5, 0);
        physical.setVelocity(3, 4);
        physical.setMomentOfInertia(2);
        physical.setAngularVelocity(3);
        physical.setHeading(new Angle2D(0.25));
        physical.addForce(new Vec2(2, 3), new Vec2(4, 0));
        var generator = new SnapshotGenerator();
        generator.capturePreparedForces(state.physics, 0.1);
        physical.clearForces();

        SnapshotContext firstContext = context(1);
        generator.publish(state, firstContext);
        EntitySnapshot first = generator.snapshotOf(physical).orElseThrow();
        PhysicsSnapshot physics = first.physics();
        assertEquals(new SnapshotVector(2, 3), physics.appliedForce());
        assertEquals(12, physics.torque());
        assertEquals(new SnapshotVector(3 * physical.getMass(), 4 * physical.getMass()), physics.momentum());
        assertEquals(6, physics.angularMomentum());
        assertEquals(0.25, physics.heading(), 1e-15);
        assertEquals(CelestialBody.Kind.PLANET, first.component(CelestialSnapshot.class).orElseThrow().kind());
        assertTrue(first.component(VisualSnapshot.class).isPresent());

        physical.setPosition(1000, 2000);
        physical.setVelocity(90, 99);
        physical.setHeading(new Angle2D(1.25));
        generator.publish(state, context(2));
        EntitySnapshot current = generator.snapshotOf(physical).orElseThrow();
        assertEquals(first.identity(), current.identity());
        assertEquals(firstContext, first.context());
        assertEquals(new SnapshotVector(110.5, 0), physics.position());
        assertEquals(new SnapshotVector(3, 4), physics.velocity());
        assertEquals(0.25, physics.heading(), 1e-15);
        assertThrows(UnsupportedOperationException.class, new ClearComponents(first));
        assertThrows(UnsupportedOperationException.class, new ClearOrbits(first));
    }

    @Test
    void generatedWorldPublishesOnlyCelestialEntitiesWithFrozenSurfaceReferences() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        var generator = new SnapshotGenerator();
        generator.publish(state, context(1));

        assertEquals(state.physics.bodies.size(), generator.snapshots().size());
        int entityIndex = 0;
        for (var entity : generator.snapshots()) {
            assertTrue(entity.component(CelestialSnapshot.class).isPresent());
            assertTrue(entity.component(VisualSnapshot.class).isPresent());
            assertFalse(entity.identity().name().startsWith("SHIP"));
            assertEquals(state.physics.bodies.size() - 1, entity.orbits().size());
            assertSame(entity, generator.snapshotOf(state.physics.bodies.get(entityIndex++)).orElseThrow());
        }

        CelestialBody planet = bodyOfKind(state.universe.starSystems.iterator().next(), CelestialBody.Kind.PLANET);
        EntitySnapshot snapshot = generator.snapshotOf(planet.physicalBody).orElseThrow();
        boolean hasStarReference = false;
        for (OrbitSnapshot orbit : snapshot.orbits()) {
            if (orbit.reference().identity().name().startsWith("STAR")) {
                hasStarReference = true;
                double dx = planet.physicalBody.getUniversePosition().x - orbit.reference().physics().position().x();
                double dy = planet.physicalBody.getUniversePosition().y - orbit.reference().physics().position().y();
                assertEquals(Math.hypot(dx, dy) - (planet.getRadius() + orbit.reference().surfaceRadius()), orbit.surfaceSeparation().orElseThrow(), 1e-7);
            }
        }
        assertTrue(hasStarReference);
    }

    @Test
    void inspectionUsesTheCapturedOrbitalReference() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        StarSystem system = state.universe.starSystems.iterator().next();
        CelestialBody planet = bodyOfKind(system, CelestialBody.Kind.PLANET);
        var generator = new SnapshotGenerator();
        generator.publish(state, context(1));
        EntitySnapshot original = generator.snapshotOf(planet.physicalBody).orElseThrow();
        OrbitSnapshot selected = original.orbits().get(0);

        EntitySnapshot inspected = SnapshotGenerator.inspect(original, selected.reference());
        InspectionSnapshot observation = inspected.component(InspectionSnapshot.class).orElseThrow();
        assertEquals(selected.reference().identity(), observation.reference().orElseThrow().identity());
        assertEquals(selected.prediction().relativePosition(), observation.position());
        assertEquals(ReferenceFrame.capture(selected.reference().physics()).getVel(original.physics()), observation.velocity());
        assertTrue(observation.orbit().isPresent());
    }

    private static SnapshotContext context(long update) {
        return new SnapshotContext(update, update * 0.1, 1, SimulationEnvironment.SOLAR_SYSTEM.getArgument());
    }

    private static CelestialBody bodyOfKind(StarSystem system, CelestialBody.Kind kind) {
        for (CelestialBody body : system.bodies) {
            if (body.getKind() == kind) {
                return body;
            }
        }
        throw new AssertionError("Missing celestial kind " + kind);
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
}
