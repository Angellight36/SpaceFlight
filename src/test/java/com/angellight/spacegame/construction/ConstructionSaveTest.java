package com.angellight.spacegame.construction;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConstructionSaveTest {
    @Test
    void restoresNestedOrbitingBodiesConnectionsAndControls(@TempDir Path directory) throws IOException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        ID planet = state.universe.bodies.iterator().next().getID();
        PhysicalComponent frame = ComponentPreset.BEAM.create(state.construction, planet);
        frame.setPosition(new Vec3(750000, 123, 23));
        frame.setVelocity(new Vec3(0.125, 298, 2));
        frame.setAngularVelocity(new Vec3(0.1, 0.2, 0.3));
        ForceComponent thrust = (ForceComponent) ComponentPreset.THRUSTER.create(state.construction, frame.getID());
        thrust.setPosition(new Vec3(0, -0.5, 0));
        thrust.setDirection(new Vec3(1, 2, 3));
        thrust.setBinding(new ThrottleBinding(ThrottleBinding.Channel.IK, -1));
        thrust.setThrottle(0.75);
        PhysicalComponent satellite = ComponentPreset.BLOCK.create(state.construction, planet);
        satellite.setPosition(new Vec3(750100, 200, 100));
        PhysicalComponent hinge = ComponentPreset.BLOCK.create(state.construction, frame.getID());
        hinge.setPosition(new Vec3(0, 0.7, 0));
        Quaternion orientation = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(0, Math.PI / 2, 0), orientation);
        hinge.setOrientation(orientation);
        for (PhysicalComponent component : new PhysicalComponent[] {frame, thrust, satellite, hinge})
            state.construction.registerForPhysics(component);
        state.construction.registerForCollision(frame);
        state.construction.registerForCollision(thrust);
        state.construction.registerForCollision(hinge);
        state.construction.createConnection(frame.getID(), thrust.getID(), new Vec3(0, -0.2, 0), new Vec3(0, 0.3, 0), 100);
        state.construction.createConnection(frame.getID(), thrust.getID(), new Vec3(0.1, -0.2, 0), new Vec3(0.1, 0.3, 0), 100);
        state.construction.createConnection(frame.getID(), thrust.getID(), new Vec3(0, -0.2, 0.1), new Vec3(0, 0.3, 0.1), 100);
        state.construction.createConnection(frame.getID(), hinge.getID(), new Vec3(0, 0.2, 0), new Vec3(0, -0.5, 0), 100);
        state.construction.createConnection(frame.getID(), hinge.getID(), new Vec3(0.1, 0.2, 0), new Vec3(0, -0.5, 0.1), 100);

        long next = state.identification.getCurrentCount();
        SaveStorage storage = new SaveStorage(directory);
        storage.saveNew("craft.save", state);
        GameState loaded = storage.load("craft.save");
        assertEquals(4, loaded.construction.componentCount());
        assertEquals(5, loaded.construction.connectionCount());
        assertEquals(5, loaded.physics.size());
        assertEquals(4, loaded.collidables.size());
        assertEquals(next, loaded.identification.getCurrentCount());
        ForceComponent restored = (ForceComponent) loaded.construction.getComponent(thrust.getID());
        PhysicalComponent carrier = (PhysicalComponent) loaded.construction.getComponent(frame.getID());
        assertEquals(frame.getID(), restored.getParentID());
        assertEquals(2, restored.getDepth() - loaded.universe.bodies.iterator().next().getDepth());
        assertEquals(thrust.getBinding(), restored.getBinding());
        assertEquals(0, restored.getThrottle());
        assertEquals(thrust.getDirection().z, restored.getDirection().z, 1e-15);
        assertEquals(frame.getVelocity().y, carrier.getVelocity().y);
        assertEquals(frame.getAngularVelocity().z, carrier.getAngularVelocity().z);
        try (GameSimulation simulation = new GameSimulation(loaded, 1)) {
            for (int i = 0; i < 120; i++)
                simulation.step(1d / 240);
            assertEquals(2, simulation.getPhysicsSpace().nativeConstraintCount());
            assertTrue(simulation.getPhysicsSpace().maximumConnectionError() < 0.004);
        }
        assertEquals(next, ComponentPreset.PLATE.create(loaded.construction, planet).getID().getValue());

        Path invalid = directory.resolve("missing.save");
        String content = Files.readString(directory.resolve("craft.save"));
        Files.writeString(invalid, content.replace("Parent:" + frame.getID().getValue(), "Parent:99999"));
        assertThrows(IOException.class, new Executable() {
            @Override public void execute() throws IOException { storage.load("missing.save"); }
        });
    }
}
