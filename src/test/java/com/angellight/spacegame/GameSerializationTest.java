package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.IdentityHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.SimulationEnvironment;

class GameSerializationTest {
    @Test
    void savePreservesMassGeometryAndPreparedLoads() {
        GameState original = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody body = BodyFactory.planet(original.identification).spawn(original.universe);
        Box massGeometry = new Box(2, 1, 3);
        body.setMassGeometry(massGeometry);
        body.setInertiaTensor(new InertiaTensor(25, 30, 35, 1, 2, 3));
        Quaternion rotation = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(0.2, -0.3, 0.75), rotation);
        body.setOrientation(rotation);
        body.setRestitutionCoefficient(0.35);
        body.setFrictionCoefficient(0.7);
        body.applyForce(new Vec3(7, -2, 0), new Vec3(5, 2, 0));
        body.applyTorque(new Vec3(-4, 2, 1));

        GameState restored = restore(serialize(original));
        CelestialBody copy = restored.universe.bodies.iterator().next();

        assertEquals(massGeometry, copy.getMassGeometry());
        assertEquals(body.getCenterOfMass().x, copy.getCenterOfMass().x, 1e-12);
        assertEquals(body.getCenterOfMass().y, copy.getCenterOfMass().y, 1e-12);
        assertEquals(body.getInertiaTensor(), copy.getInertiaTensor());
        assertEquals(body.getAccumulatedForce().x, copy.getAccumulatedForce().x, 1e-12);
        assertEquals(body.getAccumulatedForce().y, copy.getAccumulatedForce().y, 1e-12);
        assertEquals(body.getAccumulatedTorque().z, copy.getAccumulatedTorque().z, 1e-12);
        assertEquals(body.getRestitutionCoefficient(), copy.getRestitutionCoefficient(), 1e-12);
        assertEquals(body.getFrictionCoefficient(), copy.getFrictionCoefficient(), 1e-12);
    }

    @Test
    void saveRestoresParentFramesWhenTheParentWasAddedLater() {
        GameState original = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody grandchild = BodyFactory.moon(original.identification).spawn(original.universe);
        CelestialBody child = BodyFactory.planet(original.identification).position(20, 5, 0).spawn(original.universe);
        CelestialBody parent = BodyFactory.star(original.identification).position(-10, 3, 0).spawn(original.universe);
        grandchild.changeParentID(child.getID(), original.identities);
        child.changeParentID(parent.getID(), original.identities);

        GameState restored = restore(serialize(original));
        java.util.Iterator<CelestialBody> bodies = restored.universe.bodies.iterator();
        CelestialBody restoredGrandchild = bodies.next();
        CelestialBody restoredChild = bodies.next();
        CelestialBody restoredParent = bodies.next();

        assertEquals(grandchild.getID(), restoredGrandchild.getID());
        assertEquals(child.getID(), restoredGrandchild.getParentID());
        assertEquals(parent.getID(), restoredChild.getParentID());
        assertEquals(child.getID(), restoredChild.getID());
        assertEquals(parent.getID(), restoredParent.getID());
        assertEquals(List.of(parent.getID()), restored.universe.getChildIDs());
        assertEquals(List.of(child.getID()), restoredParent.getChildIDs());
        assertEquals(List.of(grandchild.getID()), restoredChild.getChildIDs());
        assertEquals(1, restoredParent.getDepth());
        assertEquals(2, restoredChild.getDepth());
        assertEquals(3, restoredGrandchild.getDepth());
    }

    @Test
    void loadingRejectsOrphanedAndCyclicCelestialFrames() {
        GameState original = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody parent = BodyFactory.star(original.identification).spawn(original.universe);
        CelestialBody child = BodyFactory.planet(original.identification).spawn(original.universe);
        child.changeParentID(parent.getID(), original.identities);

        String saved = serialize(original);
        String rootLink = "ParentID:" + original.universe.getID().getValue() + "\n";
        assertTrue(saved.contains(rootLink));
        rejectsSave(saved.replace(rootLink, "ParentID:9000\n"));
        rejectsSave(saved.replace(rootLink, "ParentID:null\n"));
        rejectsSave(saved.replace(rootLink, "ParentID:" + child.getID().getValue() + "\n"));
    }

    @Test
    void savedCelestialStateRoundTripsAndContinuesFromTheSameWorldState() {
        GameState original = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        try (GameSimulation simulation = new GameSimulation(original)) {
            simulation.advance(0.25, 8);
        }
        String saved = serialize(original);
        GameState restored = restore(saved);

        assertEquals(original.getID(), restored.getID());
        assertEquals(original.getEnvironment(), restored.getEnvironment());
        assertEquals(original.getSimulationSeconds(), restored.getSimulationSeconds());
        assertEquals(original.physics.size(), restored.physics.size());
        assertEquals(count(original.universe.bodies), count(restored.universe.bodies));
        assertSame(restored.physics, restored.universe.getPhysicalBodyRegistry());
        assertBodiesEqual(original, restored);

        try (GameSimulation originalSimulation = new GameSimulation(original); GameSimulation restoredSimulation = new GameSimulation(restored)) {
            originalSimulation.advance(0.125, 4);
            restoredSimulation.advance(0.125, 4);
        }
        assertEquals(serialize(original), serialize(restored));
    }

    @Test
    void everySerializedCelestialBodyResolvesToItsRegisteredPhysicalBody() {
        GameState original = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        GameState restored = restore(serialize(original));
        IdentityHashMap<PhysicalBody, Boolean> registered = new IdentityHashMap<>();
        for (PhysicalBody body : restored.physics) {
            registered.put(body, Boolean.TRUE);
        }
        int count = 0;
        for (CelestialBody body : restored.universe.bodies) {
            assertTrue(registered.containsKey(body));
            count++;
        }
        assertEquals(restored.physics.size(), count);
    }

    private static void assertBodiesEqual(GameState expected, GameState actual) {
        for (int index = 0; index < expected.physics.size(); index++) {
            PhysicalBody first = expected.physics.get(index);
            PhysicalBody second = actual.physics.get(index);
            assertEquals(first.getID(), second.getID());
            assertEquals(first.getMass(), second.getMass());
            assertEquals(first.getGravitationalMass(), second.getGravitationalMass());
            ReferenceFrameTransform.State firstState = ReferenceFrameTransform.capture(first, expected.identities);
            ReferenceFrameTransform.State secondState = ReferenceFrameTransform.capture(second, actual.identities);
            assertEquals(firstState.origin().x, secondState.origin().x, 1e-12);
            assertEquals(firstState.origin().y, secondState.origin().y, 1e-12);
            assertEquals(firstState.velocity().x, secondState.velocity().x, 1e-12);
            assertEquals(firstState.velocity().y, secondState.velocity().y, 1e-12);
            assertEquals(firstState.origin().z, secondState.origin().z, 1e-12);
            assertEquals(firstState.velocity().z, secondState.velocity().z, 1e-12);
            assertEquals(firstState.angularVelocity().x, secondState.angularVelocity().x, 1e-12);
            assertEquals(firstState.angularVelocity().y, secondState.angularVelocity().y, 1e-12);
            assertEquals(firstState.angularVelocity().z, secondState.angularVelocity().z, 1e-12);
        }
    }

    private static int count(Iterable<?> values) {
        int count = 0;
        for (Object value : values) {
            count++;
        }
        return count;
    }

    private static String serialize(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private static GameState restore(String text) {
        return GameSerialization.createRegistry().bind(SerializationParser.parse(text)).get("GameState").asObject(GameState.class);
    }

    private static void rejectsSave(String text) {
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                restore(text);
            }
        });
    }
}
