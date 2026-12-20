package com.angellight.spacegame.physics;

import static com.angellight.spacegame.physics.SpatialTestSupport.*;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec3;

class PhysicalHierarchyTest {
    @Test
    void smallLocalCoordinatesSurviveDistantParentAndReparenting() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody planet = new TestPhysicalBody(world.ids, 10);
        planet.setPosition(new Vec3(1e14, -1e14, 1e14));
        planet.setOrientation(rotation(0.4, 0.2, -0.1));
        world.spawn(planet);
        TestPhysicalBody frame = new TestPhysicalBody(world.ids, 10);
        frame.setPosition(new Vec3(0.25, 0.5, -0.75));
        frame.setAngularVelocity(new Vec3(0.1, 0.2, 0.3));
        world.spawn(frame, planet.getID());
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        child.setPosition(new Vec3(0.125, -0.25, 0.375));
        child.setVelocity(new Vec3(1, 2, 3));
        world.spawn(child, planet.getID());
        KinematicTransform before = ReferenceFrameTransform.resolveKinematic(child, planet, world.identities);
        child.changeParentID(frame.getID(), world.identities);
        KinematicTransform after = ReferenceFrameTransform.resolveKinematic(child, planet, world.identities);
        Vec3 a = new Vec3(0,0,0), b = new Vec3(0,0,0);
        before.getTranslation(a); after.getTranslation(b); vector(b, a, 1e-12);
        before.getVelocity(a); after.getVelocity(b); vector(b, a, 1e-12);
    }
}
