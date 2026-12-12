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
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;

class SnapshotGeneratorTest {
    @Test
    void celestialSnapshotsFreezePoseForcesAndIdentityAcrossLaterPublications() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody planet = bodyOfKind(state.universe, CelestialBody.Kind.PLANET);
        planet.setPosition(new Vec2(110.5, 0));
        planet.setVelocity(new Vec2(3, 4));
        planet.setMomentOfInertia(2);
        planet.setAngularVelocity(3);
        planet.setOrientation(new Angle2D(0.25));
        planet.applyForce(new Vec2(2, 3), new Vec2(4, 0));
        Vec2 initialCenterOfMassPosition = planet.getUniverseCenterOfMassPosition();
        Vec2 initialCenterOfMassVelocity = planet.getUniverseCenterOfMassVelocity();
        Angle2D initialHeading = planet.getUniverseHeading();
        ReferenceFrameTransform.State initialFrame = ReferenceFrameTransform.capture(planet, state.identities);
        var generator = new SnapshotGenerator();
        generator.capturePreparedForces(state.physics, state.identities, 0.1);
        planet.clearForces();

        SnapshotContext firstContext = context(1);
        generator.publish(state, firstContext);
        EntitySnapshot first = generator.snapshotOf(planet).orElseThrow();
        PhysicsSnapshot physics = first.physics();
        assertEquals(new SnapshotVector(2 * initialHeading.getCos() - 3 * initialHeading.getSin(), 2 * initialHeading.getSin() + 3 * initialHeading.getCos()), physics.appliedForce());
        assertEquals(12, physics.torque());
        assertEquals(new SnapshotVector(planet.getMass() * initialCenterOfMassVelocity.x, planet.getMass() * initialCenterOfMassVelocity.y), physics.momentum());
        assertEquals(planet.getMomentOfInertia() * initialFrame.angularVelocity(), physics.angularMomentum());
        assertEquals(initialHeading.getTheta(), physics.heading(), 1e-15);
        assertEquals(CelestialBody.Kind.PLANET, first.component(CelestialSnapshot.class).orElseThrow().kind());
        assertTrue(first.component(VisualSnapshot.class).isPresent());

        planet.setPosition(new Vec2(1000, 2000));
        planet.setVelocity(new Vec2(90, 99));
        planet.setOrientation(new Angle2D(1.25));
        generator.publish(state, context(2));
        EntitySnapshot current = generator.snapshotOf(planet).orElseThrow();
        assertEquals(first.identity(), current.identity());
        assertEquals(firstContext, first.context());
        assertEquals(new SnapshotVector(initialCenterOfMassPosition.x, initialCenterOfMassPosition.y), physics.position());
        assertEquals(new SnapshotVector(initialCenterOfMassVelocity.x, initialCenterOfMassVelocity.y), physics.velocity());
        assertEquals(initialHeading.getTheta(), physics.heading(), 1e-15);
        assertThrows(UnsupportedOperationException.class, new ClearComponents(first));
        assertThrows(UnsupportedOperationException.class, new ClearOrbits(first));
    }

    @Test
    void generatedWorldPublishesOnlyCelestialEntitiesWithFrozenSurfaceReferences() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        var generator = new SnapshotGenerator();
        generator.publish(state, context(1));

        assertEquals(state.physics.size(), generator.snapshots().size());
        int entityIndex = 0;
        for (var entity : generator.snapshots()) {
            assertTrue(entity.component(CelestialSnapshot.class).isPresent());
            assertTrue(entity.component(VisualSnapshot.class).isPresent());
            assertFalse(entity.identity().name().startsWith("SHIP"));
            assertEquals(state.physics.size() - 1, entity.orbits().size());
            assertSame(entity, generator.snapshotOf(state.physics.get(entityIndex++)).orElseThrow());
        }

        CelestialBody planet = bodyOfKind(state.universe, CelestialBody.Kind.PLANET);
        EntitySnapshot snapshot = generator.snapshotOf(planet).orElseThrow();
        boolean hasStarReference = false;
        for (OrbitSnapshot orbit : snapshot.orbits()) {
            if (orbit.reference().identity().name().startsWith("STAR")) {
                hasStarReference = true;
                double dx = planet.getUniversePosition().x - orbit.reference().physics().position().x();
                double dy = planet.getUniversePosition().y - orbit.reference().physics().position().y();
                assertEquals(Math.hypot(dx, dy) - (planet.getRadius() + orbit.reference().surfaceRadius()), orbit.surfaceSeparation().orElseThrow(), 1e-7);
            }
        }
        assertTrue(hasStarReference);
    }

    @Test
    void inspectionUsesTheCapturedOrbitalReference() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody planet = bodyOfKind(state.universe, CelestialBody.Kind.PLANET);
        var generator = new SnapshotGenerator();
        generator.publish(state, context(1));
        EntitySnapshot original = generator.snapshotOf(planet).orElseThrow();
        OrbitSnapshot selected = original.orbits().get(0);

        EntitySnapshot inspected = SnapshotGenerator.inspect(original, selected.reference());
        InspectionSnapshot observation = inspected.component(InspectionSnapshot.class).orElseThrow();
        assertEquals(selected.reference().identity(), observation.reference().orElseThrow().identity());
        assertEquals(selected.prediction().relativePosition(), observation.position());
        assertEquals(relativeVelocity(original.physics(), selected.reference().physics()), observation.velocity());
        assertTrue(observation.orbit().isPresent());
    }

    private static SnapshotContext context(long update) {
        return new SnapshotContext(update, update * 0.1, 1, SimulationEnvironment.SOLAR_SYSTEM.getArgument());
    }

    private static SnapshotVector relativeVelocity(PhysicsSnapshot body, PhysicsSnapshot reference) {
        double angle = -reference.heading();
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        double positionX = body.position().x() - reference.position().x();
        double positionY = body.position().y() - reference.position().y();
        double relativePositionX = positionX * cosine - positionY * sine;
        double relativePositionY = positionX * sine + positionY * cosine;
        double velocityX = body.velocity().x() - reference.velocity().x();
        double velocityY = body.velocity().y() - reference.velocity().y();
        double relativeVelocityX = velocityX * cosine - velocityY * sine;
        double relativeVelocityY = velocityX * sine + velocityY * cosine;
        return new SnapshotVector(relativeVelocityX + reference.angularVelocity() * relativePositionY,
                relativeVelocityY - reference.angularVelocity() * relativePositionX);
    }

    private static CelestialBody bodyOfKind(Universe universe, CelestialBody.Kind kind) {
        for (CelestialBody body : universe.bodies) {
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
