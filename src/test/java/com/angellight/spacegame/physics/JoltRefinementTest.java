package com.angellight.spacegame.physics;

import static com.angellight.spacegame.physics.SpatialTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.SimulationEnvironment;

class JoltRefinementTest {
    @Test
    void independentSpacesMergeForContactAndSeparateAgain() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent a = body(state, -1500, 0, 0), b = body(state, 1500, 0, 0);
        state.construction.registerForCollision(a); state.construction.registerForCollision(b);
        a.setRestitutionCoefficient(1); b.setRestitutionCoefficient(1);
        a.setVelocity(new Vec3(100, 0, 0)); b.setVelocity(new Vec3(-100, 0, 0));
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.1);
            assertEquals(2, physics.spaceCount());
            for (int i = 0; i < 148; i++) physics.step(0.1);
            assertTrue(physics.sharesSpace(a, b));
            for (int i = 0; i < 150; i++) physics.step(0.001);
            assertTrue(a.getVelocity().x < 0);
            assertTrue(b.getVelocity().x > 0);
            a.setPosition(new Vec3(-5000, 0, 0)); b.setPosition(new Vec3(5000, 0, 0));
            for (int i = 0; i < 61; i++) physics.step(0.001);
            assertEquals(2, physics.spaceCount());
        }
    }

    @Test
    void changingOneConnectionRetainsOtherNativeConstraints() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent a = body(state, 0, 0, 0), b = body(state, 2, 0, 0), c = body(state, 4, 0, 0);
        state.construction.createConnection(a.getID(), b.getID(), new Vec3(1,0,0), new Vec3(-1,0,0), 100);
        var removable = state.construction.createConnection(b.getID(), c.getID(), new Vec3(1,0,0), new Vec3(-1,0,0), 100);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.001);
            Object original = physics.constraintIdentity(a, b);
            assertNotNull(original);
            state.construction.removeConnection(removable.getID());
            physics.step(0.001);
            assertSame(original, physics.constraintIdentity(a, b));
            assertEquals(1, physics.nativeConstraintCount());
        }
    }

    @Test
    void invalidCapacityAndClosedWorldRejectFurtherUse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { new JoltPhysicsSpace(state, 0); }
        });
        JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1);
        physics.close();
        physics.close();
        assertThrows(IllegalStateException.class, new Executable() {
            @Override public void execute() { physics.step(0.01); }
        });
    }
}
