package com.angellight.spacegame.world;

import java.util.Objects;

import com.angellight.engine.Registry;
import com.angellight.engine.render.Renderable;

import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;

/**
 * Owns celestial bodies and delegates their force preparation. Spawning adds
 * hierarchy membership and registers physical state and currently owned visuals
 * with the shared registries. Body iteration is read-only so spawning cannot
 * bypass the single-system ownership check.
 */
public class StarSystem {
    private final Registry<CelestialBody> registeredBodies = new Registry<>();
    /** Live, read-only iteration over bodies spawned into this system. */
    public final Iterable<CelestialBody> bodies = registeredBodies;
    private final PhysicsRegistry physicsRegistry;
    private final RenderableRegistry renderables;

    /** Uses the existing shared registries for bodies spawned into this system. */
    public StarSystem(PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry cannot be null");
        this.renderables = Objects.requireNonNull(renderables, "renderables cannot be null");
    }

    /**
     * Claims and registers a body and its components. Repeated spawning into this
     * system is safe; a different owner is rejected before registration changes.
     *
     * @throws IllegalStateException if the body already belongs to another system
     */
    public CelestialBody spawn(CelestialBody body) {
        Objects.requireNonNull(body, "body cannot be null").claimSystem(this);
        registeredBodies.add(body);
        physicsRegistry.bodies.add(body.physicalBody);
        for (Renderable renderable : body.renderables) {
            renderables.add(renderable);
        }
        return body;
    }

    /**
     * Prepares each owned body's forces. Shared gravity and physics integration
     * run in their own phases over the physical registry.
     */
    public void updateForces() {
        for (CelestialBody body : bodies) {
            body.updateForces();
        }
    }
}
