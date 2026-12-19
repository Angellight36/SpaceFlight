package com.angellight.spacegame;

import java.util.Objects;
import java.util.function.DoubleConsumer;

import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.ForceComponent;

import com.angellight.spacegame.physics.ConnectionSolver;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.PhysicsSolver;
import com.angellight.spacegame.physics.RigidBodyResponseSolver;
import com.angellight.spacegame.physics.TranslatingReferenceFrame;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.math.Vec2;

/** Advances continuous loads, instantaneous responses, contact corrections and parent-relative motion. */
public final class GameSimulation {
    private final GameState state;
    private final GravitySolver gravity;
    private final ConnectionSolver connections;
    private final PhysicsSolver physics;
    private final RigidBodyResponseSolver response;

    public GameSimulation(GameState state) {
        this.state = Objects.requireNonNull(state, "state");
        gravity = new GravitySolver(state.physics, state.identities);
        connections = new ConnectionSolver(state.construction, state.physics, state.identities);
        physics = new PhysicsSolver(state.physics);
        response = new RigidBodyResponseSolver(state.construction, state.physics, state.collidables, state.identities);
    }

    public GameState getState() { return state; }

    public void step(double seconds) {
        advance(seconds, 1, null);
    }

    public void advance(double seconds, int physicsSteps) {
        advance(seconds, physicsSteps, null);
    }

    public void advance(double seconds, int physicsSteps, DoubleConsumer finalPreparedObserver) {
        if (!Double.isFinite(seconds) || seconds <= 0 || physicsSteps < 1) {
            throw new IllegalArgumentException("Duration and subdivisions must be positive");
        }
        double dt = seconds / physicsSteps;
        double start = state.getSimulationSeconds();
        double end = start + seconds;
        if (dt <= 0 || !Double.isFinite(end) || end <= start) {
            throw new IllegalArgumentException("Physics interval or resulting clock is not representable");
        }
        for (int step = 0; step < physicsSteps; step++) {
            state.universe.updateForces();
            for (Component component : state.construction.getComponents()) {
                if (component instanceof ForceComponent force && state.physics.contains(force)) {
                    force.generateForce();
                }
            }
            gravity.updateForces();
            for (Component component : state.construction.getComponents()) {
                if (component instanceof PhysicalBody body && state.physics.contains(body)) {
                    ImmutableReferenceFrame parent = state.identities.get(body.getParentID(), ImmutableReferenceFrame.class);
                    if (parent instanceof TranslatingReferenceFrame frame) {
                        Vec2 acceleration = frame.anchorAcceleration();
                        Vec2 local = ReferenceFrameTransform.transformDirection(frame, body, acceleration, state.identities);
                        body.applyForce(new Vec2(-local.x * body.getMass(), -local.y * body.getMass()));
                    }
                }
            }
            connections.updateForces();
            if (step == physicsSteps - 1 && finalPreparedObserver != null) {
                finalPreparedObserver.accept(start + step * dt);
            }
            physics.integrateForces(dt);
            response.resolveRequestedImpulses();
            physics.integrateMotion(dt);
            response.resolveCollisionImpulses();
            response.resolveDisplacements();
            response.resolvePostDisplacementVelocities();
            state.completePhysicsStep(step == physicsSteps - 1 ? end : start + (step + 1) * dt);
        }
    }
}
