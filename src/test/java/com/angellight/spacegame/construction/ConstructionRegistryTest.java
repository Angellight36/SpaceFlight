package com.angellight.spacegame.construction;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConstructionRegistryTest {
    @Test
    void registrationAndRemovalKeepOwnershipAndConnectionsConsistent() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        var a = state.construction.createPhysicalComponent(new Sphere(1), 2, new Vec3(0,0,0), new Sphere(1).massProperties(2).inertia());
        var b = state.construction.createPhysicalComponent(new Sphere(1), 2, new Vec3(0,0,0), new Sphere(1).massProperties(2).inertia());
        b.setPosition(new Vec3(2,0,0));
        assertSame(a, state.identities.get(a.getID()));
        assertEquals(0, state.physics.size());
        state.construction.registerForPhysics(a);
        state.construction.registerForPhysics(b);
        state.construction.registerForCollision(a);
        var connection = state.construction.createConnection(a.getID(), b.getID(), new Vec3(1,0,0), new Vec3(-1,0,0), 10);
        assertEquals(1, state.construction.connectionCount());
        assertTrue(state.construction.removeComponent(b.getID()));
        assertNull(state.construction.getConnection(connection.getID()));
        assertEquals(1, state.physics.size());
        assertNull(state.identities.get(b.getID()));
    }

    @Test
    void rejectsInvalidAndSeparatedActiveConnectionsWithoutAllocating() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        var a = state.construction.createPhysicalComponent(new Box(1,1,1), 1, new Vec3(0,0,0), new Box(1,1,1).massProperties(1).inertia());
        var b = state.construction.createPhysicalComponent(new Box(1,1,1), 1, new Vec3(0,0,0), new Box(1,1,1).massProperties(1).inertia());
        b.setPosition(new Vec3(0,0,3));
        state.construction.registerForPhysics(a); state.construction.registerForPhysics(b);
        long before = state.identification.getCurrentCount();
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { state.construction.createConnection(a.getID(), b.getID(), new Vec3(0,0,1), new Vec3(0,0,-1), 10); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { state.construction.createConnection(a.getID(), new ID(99999), new Vec3(0,0,0), new Vec3(0,0,0), 10); }
        });
        assertEquals(before, state.identification.getCurrentCount());
    }

    @Test
    void uniformSolidMassPropertiesUseThreeAxes() {
        var properties = new Box(1, 2, 3).massProperties(6);
        assertEquals(48, properties.volume(), 1e-12);
        assertEquals(26, properties.inertia().xx(), 1e-12);
        assertEquals(20, properties.inertia().yy(), 1e-12);
        assertEquals(10, properties.inertia().zz(), 1e-12);
    }
}
