package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.engine.Registry;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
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
    /** Live registry of bodies participating in physics for this state. */
    public final Registry<PhysicalBody> bodies = new Registry<>();

    /**
     * Creates an empty physics registry backed by the supplied state allocator.
     *
     * @param identification state-owned allocator for persistent IDs
     */
    public PhysicsRegistry(IDGenerator identification) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        id = identification.nextID();
    }

    private PhysicsRegistry(IDGenerator identification, long id) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        this.id = identification.requireIssued(id);
    }

    /**
     * Exposes the allocator shared by the physical bodies in this game state.
     *
     * @return state-owned allocator for persistent physical-body IDs
     */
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

        /**
         * Includes additional entity-owned bodies even if they are not currently registered.
         *
         * @param registry physics registry whose state supplies body definitions
         * @param definitions iterable of physical definitions, including any inactive entity-owned bodies the save
         *     must retain
         * @return serialized definitions indexed by persistent body identity
         * @throws IllegalArgumentException if the registry or a physical definition uses an unsupported
         *     implementation, or a body uses another ID allocator
         */
        public SerializationBuffer serialize(PhysicsRegistry registry, Iterable<PhysicalBody> definitions) {
            if (registry.getClass() != PhysicsRegistry.class) {
                throw new IllegalArgumentException("Unsupported PhysicsRegistry subtype: " + registry.getClass().getName());
            }
            List<PhysicalBody> supported = new ArrayList<>();
            for (PhysicalBody body : definitions) {
                if (body.getClass() != PhysicalBody.class) {
                    throw new IllegalArgumentException("Unsupported PhysicalBody subtype in a GameState: " + body.getClass().getName());
                }
                if (body.getIdentification() != registry.identification) {
                    throw new IllegalArgumentException("Physical body uses a different IDGenerator");
                }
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
                if (!registry.bodies.add(body)) {
                    throw new IllegalArgumentException("Duplicate physical registry member: " + body.getID());
                }
            }
            return registry;
        }
    }

    /**
     * Advances physical state once, after ship and universe forces have been
     * prepared. Holds force and torque constant for the interval and integrates
     * position, velocity and rotation in universe axes. All predictions are captured
     * before committing parents before children. This performs no collision solving.
     *
     * @param secondsPerStep simulated duration of the integration step, in seconds
     * @throws IllegalArgumentException if secondsPerStep is not positive and
     *                                  finite;
     *                                  no registered state changes when validation
     *                                  fails
     */
    public void update(double secondsPerStep) {
        advancePrepared(secondsPerStep, true);
    }

    /**
     * Integrates the same constant-force motion equations as {@link #update(double)} while
     * optionally retaining prepared loads for another segment of the same outer interval.
     * Segmented collision advancement must leave these loads intact until the full interval ends.
     */
    void advancePrepared(double secondsPerStep, boolean consumeForces) {
        requireValidTimestep(secondsPerStep);
        List<MotionUpdate> updates = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            updates.add(new MotionUpdate(body, MotionTrajectory.capture(body).at(secondsPerStep)));
        }
        sortByFrameDepth(updates);
        for (MotionUpdate update : updates) {
            PhysicalBody body = update.body();
            MotionTrajectory.State state = update.state();
            body.setPosition(state.x(), state.y());
            body.setHeading(new Angle2D(state.heading()));
            body.setVelocity(state.velocityX(), state.velocityY());
            body.setAcceleration(state.accelerationX(), state.accelerationY());
            body.setAngularVelocity(state.angularVelocity());
            body.setAngularAcceleration(state.angularAcceleration());
            if (consumeForces) {
                body.clearForces();
            }
        }
    }

    /** Clears each body's prepared external force and torque after a segmented interval commits. */
    void clearPreparedForces() {
        for (PhysicalBody body : bodies) {
            body.clearForces();
        }
    }

    /**
     * Integrates prepared forces into velocities and clears them, leaving positions
     * available for contact solving. This legacy split-phase operation does not
     * itself integrate position; use {@link #update(double)} for constant-acceleration motion.
     *
     * @param secondsPerStep simulated duration of the integration step, in seconds
     */
    public void updateVelocities(double secondsPerStep) {
        requireValidTimestep(secondsPerStep);
        List<VelocityUpdate> updates = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            Vec2 oldVelocity = body.getVelocity();
            Vec2 force = body.getAccumulatedForceRef();
            Vec2 acceleration = new Vec2(force.x / body.getMass(), force.y / body.getMass());
            Vec2 velocity = new Vec2(oldVelocity.x + acceleration.x * secondsPerStep, oldVelocity.y + acceleration.y * secondsPerStep);
            double angularAcceleration = body.getAccumulatedTorque() / body.getMomentOfInertia();
            double angularVelocity = body.getAngularVelocity() + angularAcceleration * secondsPerStep;
            updates.add(new VelocityUpdate(body, acceleration, velocity, angularAcceleration, angularVelocity));
        }
        sortByFrameDepth(updates);
        for (VelocityUpdate update : updates) {
            PhysicalBody body = update.body();
            body.setVelocity(update.velocity());
            body.setAcceleration(update.acceleration());
            body.setAngularVelocity(update.angularVelocity());
            body.setAngularAcceleration(update.angularAcceleration());
            body.clearForces();
        }
    }

    /**
     * Advances positions using the current, optionally collision-corrected
     * velocities held constant; does not consume forces. This legacy split phase does not
     * reconstruct the acceleration history; use {@link #update(double)} for complete motion.
     *
     * @param secondsPerStep simulated duration of the integration step, in seconds
     */
    public void updatePositions(double secondsPerStep) {
        requireValidTimestep(secondsPerStep);
        List<PositionUpdate> updates = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            Vec2 position = body.getPosition();
            Vec2 velocity = body.getVelocity();
            Angle2D heading = body.getHeading();
            double angularVelocity = body.getAngularVelocity();
            position.x += velocity.x * secondsPerStep;
            position.y += velocity.y * secondsPerStep;
            heading.addAngle(angularVelocity * secondsPerStep);
            updates.add(new PositionUpdate(body, position, heading, velocity, body.getAcceleration()));
        }
        sortByFrameDepth(updates);
        for (PositionUpdate update : updates) {
            update.body().setPosition(update.position());
            update.body().setHeading(update.heading());
            // Reexpress the captured inertial derivatives after the parent's final pose.
            update.body().setVelocity(update.velocity());
            update.body().setAcceleration(update.acceleration());
        }
    }

    /** Rejects intervals that could not advance finite state in the registry integrator. */
    private void requireValidTimestep(double secondsPerStep) {
        if (!Double.isFinite(secondsPerStep) || secondsPerStep <= 0) {
            throw new IllegalArgumentException("Timestep must be positive and finite");
        }
    }

    /** Orders parent frames before children so captured inertial state is re-expressed consistently. */
    private static <T extends BodyUpdate> void sortByFrameDepth(List<T> updates) {
        for (int i = 1; i < updates.size(); i++) {
            T value = updates.get(i);
            int depth = value.body().getCoordinateFrame().getDepth();
            int j = i - 1;
            while (j >= 0 && updates.get(j).body().getCoordinateFrame().getDepth() > depth) {
                updates.set(j + 1, updates.get(j));
                j--;
            }
            updates.set(j + 1, value);
        }
    }

    private interface BodyUpdate { PhysicalBody body(); }

    private record MotionUpdate(PhysicalBody body, MotionTrajectory.State state) implements BodyUpdate { }

    private record VelocityUpdate(PhysicalBody body, Vec2 acceleration, Vec2 velocity, double angularAcceleration, double angularVelocity) implements BodyUpdate { }

    private record PositionUpdate(PhysicalBody body, Vec2 position, Angle2D heading, Vec2 velocity, Vec2 acceleration) implements BodyUpdate { }
}
