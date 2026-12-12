package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

class PhysicsSolverParentRelativeTest {
    @Test
    void anUnloadedStationaryChildKeepsItsLocalStateWhenItsParentAcceleratesAndRotates() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new TestPhysicalBody(world.ids, 4);
        parent.setPosition(new Vec2(100, -50));
        parent.setVelocity(new Vec2(3, -1));
        parent.setOrientation(new Angle2D(0.7));
        parent.setAngularVelocity(0.4);
        parent.setMomentOfInertia(2);
        world.spawn(parent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 2);
        child.setPosition(new Vec2(5, 3));
        child.setOrientation(new Angle2D(1.3));
        world.spawn(child, parent.getID());
        Vec2 initialPosition = child.getPosition();
        Angle2D initialOrientation = child.getOrientation();
        parent.applyForce(new Vec2(8, 4));
        parent.applyTorque(-1);

        new PhysicsSolver(world.bodies).update(0.75);

        assertEquals(initialPosition.x, child.getPosition().x, 0);
        assertEquals(initialPosition.y, child.getPosition().y, 0);
        assertEquals(initialOrientation.getTheta(), child.getOrientation().getTheta(), 1e-12);
        assertEquals(0, child.getVelocity().x, 0);
        assertEquals(0, child.getVelocity().y, 0);
        assertEquals(0, child.getAngularVelocity(), 0);
        assertEquals(0, child.getAcceleration().x, 0);
        assertEquals(0, child.getAcceleration().y, 0);
        assertEquals(0, child.getAngularAcceleration(), 0);
        assertNotEquals(100, parent.getPosition().x);
        assertNotEquals(0.7, parent.getOrientation().getTheta());
    }

    @Test
    void integratedBodyCanUseANonIntegratedIntermediateReferenceFrame() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody integratedParent = new TestPhysicalBody(world.ids, 4);
        world.spawn(integratedParent);
        TestReferenceFrame localReference = new TestReferenceFrame(new ID(world.ids.nextID()), integratedParent.getID());
        localReference.setPosition(new Vec2(20, -5));
        localReference.setOrientation(new Angle2D(0.4));
        world.identities.register(localReference);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 2);
        child.setPosition(new Vec2(3, 4));
        child.setVelocity(new Vec2(1, -2));
        world.spawn(child, localReference.getID());
        child.applyForce(new Vec2(4, 2));

        new PhysicsSolver(world.bodies).update(0.5);

        assertEquals(3.75, child.getPosition().x, 1e-12);
        assertEquals(3.125, child.getPosition().y, 1e-12);
        assertEquals(2, child.getVelocity().x, 1e-12);
        assertEquals(-1.5, child.getVelocity().y, 1e-12);
        assertEquals(0, localReference.getPosition().x - 20, 0);
    }

    @Test
    void preservesSmallLocalMovementAtHugeUniverseOffsets() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody distantParent = new TestPhysicalBody(world.ids, 4);
        distantParent.setPosition(new Vec2(1e18, -1e18));
        world.spawn(distantParent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 2);
        child.setPosition(new Vec2(2, -3));
        child.setVelocity(new Vec2(0.5, -0.25));
        world.spawn(child, distantParent.getID());

        new PhysicsSolver(world.bodies).update(1);

        assertEquals(2.5, child.getPosition().x, 0);
        assertEquals(-3.25, child.getPosition().y, 0);
        assertEquals(0.5, child.getVelocity().x, 0);
        assertEquals(-0.25, child.getVelocity().y, 0);
    }

    private static final class TestReferenceFrame implements ReferenceFrame {
        private final ID id;
        private ID parentID;
        private Vec2 position = new Vec2(0, 0);
        private Vec2 velocity = new Vec2(0, 0);
        private Vec2 acceleration = new Vec2(0, 0);
        private Angle2D orientation = new Angle2D(0);
        private double angularVelocity;
        private double angularAcceleration;

        private TestReferenceFrame(ID id, ID parentID) {
            this.id = id;
            this.parentID = parentID;
        }

        @Override public ID getID() { return id; }
        @Override public ID getParentID() { return parentID; }
        @Override public Vec2 getPosition() { return new Vec2(position.x, position.y); }
        @Override public Angle2D getOrientation() { return new Angle2D(orientation.getCos(), orientation.getSin()); }
        @Override public Vec2 getVelocity() { return new Vec2(velocity.x, velocity.y); }
        @Override public Vec2 getAcceleration() { return new Vec2(acceleration.x, acceleration.y); }
        @Override public double getAngularVelocity() { return angularVelocity; }
        @Override public double getAngularAcceleration() { return angularAcceleration; }
        @Override public void setParentIDRaw(ID parentID) { this.parentID = parentID; }
        @Override public void setPosition(Vec2 position) { this.position = new Vec2(position.x, position.y); }
        @Override public void setOrientation(Angle2D orientation) { this.orientation = new Angle2D(orientation.getCos(), orientation.getSin()); }
        @Override public void setVelocity(Vec2 velocity) { this.velocity = new Vec2(velocity.x, velocity.y); }
        @Override public void setAcceleration(Vec2 acceleration) { this.acceleration = new Vec2(acceleration.x, acceleration.y); }
        @Override public void setAngularVelocity(double velocity) { angularVelocity = velocity; }
        @Override public void setAngularAcceleration(double acceleration) { angularAcceleration = acceleration; }
    }
}
