package com.angellight.spacegame.physics;

import com.angellight.engine.Registry;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;
import java.util.ArrayList;
import java.util.List;

/**
 * Integrates registered physical state independently of the entities that own
 * it.
 */
public class PhysicsRegistry implements Identification, Storable<PhysicsRegistry> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    public final Registry<PhysicalBody> bodies = new Registry<>();

    public PhysicsRegistry(IDGenerator identification) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        id = identification.nextID();
    }

    private PhysicsRegistry(IDGenerator identification, long id) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        this.id = identification.requireIssued(id);
    }

    public final IDGenerator getIdentification() { return identification; }

    @Override
    public final long getID() { return id; }

    @Override
    public final Codec getCodec() { return CODEC; }

    /** Stores body definitions independently of membership, whose order controls physics iteration. */
    public static final class Codec implements SerializationCodec<PhysicsRegistry> {
        @Override
        public SerializationBuffer serialize(PhysicsRegistry registry) {
            List<PhysicalBody> definitions = new ArrayList<>();
            for (PhysicalBody body : registry.bodies) definitions.add(body);
            return serialize(registry, definitions);
        }

        /** Includes additional entity-owned bodies even if they are not currently registered. */
        public SerializationBuffer serialize(PhysicsRegistry registry, Iterable<PhysicalBody> definitions) {
            if (registry.getClass() != PhysicsRegistry.class) throw new IllegalArgumentException("Unsupported PhysicsRegistry subtype: " + registry.getClass().getName());
            List<PhysicalBody> supported = new ArrayList<>();
            for (PhysicalBody body : definitions) {
                if (body.getClass() != PhysicalBody.class) throw new IllegalArgumentException("Unsupported PhysicalBody subtype in a GameState: " + body.getClass().getName());
                if (body.getIdentification() != registry.identification) throw new IllegalArgumentException("Physical body uses a different IDGenerator");
                supported.add(body);
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", registry.id);
            data.put("Bodies", supported);
            List<Long> members = new ArrayList<>();
            for (PhysicalBody body : registry.bodies) members.add(body.getID());
            data.putIDs("Members", members);
            return data;
        }

        @Override
        public PhysicsRegistry deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            PhysicsRegistry registry = new PhysicsRegistry(identification, id);
            data.context().define(id, registry);
            for (DataNode body : data.get("Bodies").entries()) body.asObject(PhysicalBody.class);
            for (DataNode member : data.get("Members").entries()) {
                PhysicalBody body = data.context().require(member.asLong(), PhysicalBody.class);
                if (!registry.bodies.add(body)) throw new IllegalArgumentException("Duplicate physical registry member: " + body.getID());
            }
            return registry;
        }
    }

    /**
     * Advances physical state once, after ship and universe forces have been
     * prepared. Uses semi-implicit Euler: acceleration updates velocity and
     * consumes forces, then velocity updates position. This convenience method
     * performs no collision solving; GameSimulation uses the split phases below.
     *
     * @throws IllegalArgumentException if secondsPerStep is not positive and
     *                                  finite;
     *                                  no registered state changes when validation
     *                                  fails
     */
    public void update(double secondsPerStep) {
        updateVelocities(secondsPerStep);
        updatePositions(secondsPerStep);
    }

    /**
     * Integrates prepared forces into velocities and clears them, leaving positions
     * available for contact solving.
     */
    public void updateVelocities(double secondsPerStep) {
        requireValidTimestep(secondsPerStep);
        for (PhysicalBody body : bodies) {
            integrateVelocity(body, secondsPerStep);
        }
    }

    /**
     * Advances positions using the current, optionally collision-corrected
     * velocities; does not consume forces.
     */
    public void updatePositions(double secondsPerStep) {
        requireValidTimestep(secondsPerStep);
        for (PhysicalBody body : bodies) {
            var position = body.getPositionRef();
            var velocity = body.getVelocityRef();
            position.x += velocity.x * secondsPerStep;
            position.y += velocity.y * secondsPerStep;
            var angularVelocity = body.getAngularVelocity();
            if (angularVelocity != 0) {
                body.getHeadingRef().addAngle(angularVelocity * secondsPerStep);
            }
        }
    }

    private void requireValidTimestep(double secondsPerStep) {
        if (!Double.isFinite(secondsPerStep) || secondsPerStep <= 0) {
            throw new IllegalArgumentException("Timestep must be positive and finite");
        }
    }

    private void integrateVelocity(PhysicalBody body, double secondsPerStep) {
        var acceleration = body.getAccelerationRef();
        var velocity = body.getVelocityRef();
        var force = body.getAccumulatedForceRef();
        var mass = body.getMass();

        acceleration.x = force.x / mass;
        acceleration.y = force.y / mass;

        velocity.x += acceleration.x * secondsPerStep;
        velocity.y += acceleration.y * secondsPerStep;

        double angularAcceleration = body.getAccumulatedTorque() / body.getMomentOfInertia();

        body.setAngularAcceleration(angularAcceleration);
        body.setAngularVelocity(body.getAngularVelocity() + angularAcceleration * secondsPerStep);

        body.clearForces();
    }
}
