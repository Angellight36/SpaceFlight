package com.angellight.spacegame.physics;

import static com.angellight.spacegame.physics.SpatialTestSupport.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexHull;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.SimulationEnvironment;

class JoltPhysicsSpaceTest {
    @Test
    void nativeWorldAcceptsAllShapeTypesAndOffCenterLoads() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry[] shapes = {
            new Sphere(1), new Box(0.5, 0.7, 0.9),
            new ConvexHull(List.of(new Point(0,0,0), new Point(1,0,0), new Point(0,1,0), new Point(0,0,1)),
                List.of(new ConvexHull.Face(0,1,2), new ConvexHull.Face(0,3,1), new ConvexHull.Face(0,2,3), new ConvexHull.Face(1,3,2))),
            new CompoundGeometry(List.of(new CompoundGeometry.Part(new Sphere(0.25), new Vec3(-0.5,0,0), new Quaternion()),
                new CompoundGeometry.Part(new Box(0.2,0.3,0.4), new Vec3(0.5,0,0), rotation(0.2,0.3,0.4))))
        };
        for (int i = 0; i < shapes.length; i++) body(state, shapes[i], 2, new Vec3(i * 10, 0, 0));
        PhysicalComponent first = (PhysicalComponent) state.construction.getComponents().iterator().next();
        first.applyForce(new Vec3(0, 0, 10), new Vec3(0, 1, 0));
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.1);
            assertEquals(4, physics.nativeBodyCount());
            vector(first.getCenterOfMassVelocity(), 0, 0, 0.5, 2e-5);
            assertTrue(first.getAngularVelocity().x > 0.1);
        }
    }

    @Test
    void pointHingeAndFixedConnectionsUseOneNativeConstraintPerPair() {
        for (int anchors = 1; anchors <= 3; anchors++) {
            GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
            PhysicalComponent a = body(state, 0, 0, 0), b = body(state, 2, 0, 0);
            Vec3[] points = { new Vec3(1,0,0), new Vec3(1,0,0.5), new Vec3(1,0.5,0) };
            for (int i = 0; i < anchors; i++) {
                Vec3 p = points[i];
                state.construction.createConnection(a.getID(), b.getID(), p, new Vec3(p.x - 2, p.y, p.z), 100);
            }
            b.applyAngularImpulse(new Vec3(0.1, 0, 0.2));
            try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
                for (int i = 0; i < 20; i++) physics.step(0.001);
                assertEquals(1, physics.nativeConstraintCount());
                assertTrue(physics.maximumConnectionError() < 0.002);
                if (anchors == 3) vector(a.getAngularVelocity(), b.getAngularVelocity(), 0.002);
                if (anchors == 2) {
                    assertTrue(Math.abs(b.getAngularVelocity().x - a.getAngularVelocity().x) < 0.01);
                    assertTrue(Math.abs(b.getAngularVelocity().z - a.getAngularVelocity().z) > 0.01);
                }
            }
        }
    }

    @Test
    void rotatedTouchingBoxesTransferContactImpulse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Box box = new Box(0.5, 0.7, 0.4);
        PhysicalComponent a = body(state, box, 2, new Vec3(-1.2,0,0));
        PhysicalComponent b = body(state, box, 2, new Vec3(1.2,0,0));
        a.setOrientation(rotation(0.3, 0.1, 0.4)); b.setOrientation(rotation(0.3, 0.1, 0.4));
        a.setVelocity(new Vec3(2,0,0)); b.setVelocity(new Vec3(-2,0,0));
        state.construction.registerForCollision(a); state.construction.registerForCollision(b);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            for (int i = 0; i < 200; i++) physics.step(0.005);
            assertTrue(a.getVelocity().x < 1);
            assertTrue(b.getVelocity().x > -1);
        }
    }
}
