package com.angellight.spacegame.physics;

import java.util.List;
import com.angellight.spacegame.IDGenerator;

public final class R7LoadProbe {
    public static void main(String[] args) {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(ids);
        PhysicalBody a = body(ids, 1, -2);
        PhysicalBody b = body(ids, 1, 0);
        a.setVelocity(6, 2);
        a.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 0.5));
        b.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 0.5));
        a.setStructuralIntegrity(integrity());
        physics.bodies.add(a);
        physics.bodies.add(b);
        RigidCollisionAdvancer advancer = new RigidCollisionAdvancer(physics);
        advancer.advance(0.002);
        MechanicalImpact impact = advancer.drainMechanicalImpacts().get(0);
        System.out.printf("oblique normal impulse=%.9f tangential impulse=%.9f b velocity=(%.9f,%.9f)%n", impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds(), b.getVelocity().x, b.getVelocity().y);
        ids = new IDGenerator();
        physics = new PhysicsRegistry(ids);
        a = body(ids, 1, -1.995);
        b = body(ids, 1000, 0);
        a.setStructuralIntegrity(integrity());
        physics.bodies.add(a);
        physics.bodies.add(b);
        advancer = new RigidCollisionAdvancer(physics);
        MechanicalDamageSystem damage = new MechanicalDamageSystem(physics);
        int impacts = 0;
        for (int tick = 0; tick < 200; tick++) {
            a.addForce(1, 0);
            advancer.advance(0.1);
            List<MechanicalImpact> events = advancer.drainMechanicalImpacts();
            impacts += events.size();
            damage.applyInterval(tick * 0.1, 0.1, events, advancer.structuralLoads());
        }
        StructuralIntegrity state = a.getStructuralIntegrity();
        System.out.printf("safe support overlapCorrections=%d impacts=%d stress=%.9f integrity=%.9f accumulation=%.9f%n", advancer.work().overlapCorrections(), impacts, state.previousContinuousStressPascals(), state.integrity(), state.accumulatedStressPascals());
    }

    private static StructuralIntegrity integrity() {
        return new StructuralIntegrity(new StructuralMaterial(2700, 5, 10, 1, 1, 0.5, 1.2, 1, 10, 1, 1), 100);
    }

    private static PhysicalBody body(IDGenerator ids, double mass, double x) {
        PhysicalBody body = new PhysicalBody(ids, mass);
        body.setCollider(new CircleCollider(1, 0.7, 0.6));
        body.setMomentOfInertia(mass / 2);
        body.setPosition(x, 0);
        return body;
    }
}
