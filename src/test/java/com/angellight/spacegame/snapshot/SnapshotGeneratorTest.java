package com.angellight.spacegame.snapshot;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class SnapshotGeneratorTest {
    @Test
    void publicationFreezesThreeDimensionalStateAndPreparedLoads() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody planet = planet(state);
        Quaternion rotation = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(0.2, -0.3, 0.4), rotation);
        planet.setOrientation(rotation);
        planet.setAngularVelocity(new Vec3(0.1, 0.2, -0.3));
        planet.applyForce(new Vec3(2, 3, 4), new Vec3(1, -2, 3));
        var generator = new SnapshotGenerator();
        generator.capturePreparedForces(state.physics, state.identities, 0.1);
        planet.clearForces();
        generator.publish(state, context(1));
        EntitySnapshot first = generator.snapshotOf(planet).orElseThrow();
        assertTrue(first.component(CelestialSnapshot.class).isPresent());
        assertTrue(first.component(VisualSnapshot.class).isPresent());
        assertTrue(first.physics().appliedForce().length() > 0);
        assertTrue(first.physics().angularMomentum().length() > 0);
        SnapshotVector position = first.physics().position();
        planet.setPosition(new Vec3(1000, 2000, 3000));
        generator.publish(state, context(2));
        EntitySnapshot next = generator.snapshotOf(planet).orElseThrow();
        assertEquals(first.identity(), next.identity());
        assertEquals(position, first.physics().position());
        assertNotEquals(position, next.physics().position());
        assertThrows(UnsupportedOperationException.class, new Executable() {
            @Override public void execute() { first.components().clear(); }
        });
    }

    @Test
    void inspectionUsesRotatingReferenceAxesAndFrozenOrbitalReference() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        var generator = new SnapshotGenerator();
        generator.publish(state, context(1));
        EntitySnapshot original = generator.snapshotOf(planet(state)).orElseThrow();
        OrbitSnapshot selected = original.orbits().get(0);
        EntitySnapshot inspected = SnapshotGenerator.inspect(original, selected.reference());
        InspectionSnapshot observation = inspected.component(InspectionSnapshot.class).orElseThrow();
        assertEquals(selected.reference().identity(), observation.reference().orElseThrow().identity());
        assertTrue(observation.orbit().isPresent());
        assertTrue(observation.position().isFinite());
        assertTrue(observation.velocity().isFinite());
        assertEquals(state.physics.size(), generator.snapshots().size());
    }

    private static CelestialBody planet(com.angellight.spacegame.GameState state) {
        for (CelestialBody body : state.universe.bodies) if (body.getKind() == CelestialBody.Kind.PLANET) return body;
        throw new AssertionError("Missing planet");
    }
    private static SnapshotContext context(long update) {
        return new SnapshotContext(update, update * 0.1, 1, SimulationEnvironment.SOLAR_SYSTEM.getArgument());
    }
}
