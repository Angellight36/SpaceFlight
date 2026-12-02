package com.angellight.spacegame.ship;

import com.angellight.engine.render.Renderable;

import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.ShipRenderable;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Owns ship state, a configurable circular collision proxy, and force preparation from device-independent intent. */
public class SpaceShip implements SpaceShipView {
    private final PhysicsRegistry physicsRegistry;
    private final RenderableRegistry renderables;
    /** Placeholder mass is 1 kg until construction determines the ship's actual mass. */
    public final PhysicalBody physicalBody = new PhysicalBody(1);

    /** Derived client view of this ship's physical state; not authoritative state to serialize. */
    public final Renderable renderable;

    /** Creates the same ship without registering any client visuals; physics is registered explicitly by spawn/state. */
    public SpaceShip(PhysicsRegistry physicsRegistry) {
        this.physicsRegistry = java.util.Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        this.renderables = null;
        physicalBody.setCollider(new CircleCollider(0.5));
        renderable = new ShipRenderable(physicalBody.getPositionView(), physicalBody.getHeadingRef());
    }

    public SpaceShip(PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
        this.physicsRegistry = physicsRegistry;
        this.renderables = renderables;
        physicalBody.setCollider(new CircleCollider(0.5));
        renderable = new ShipRenderable(physicalBody.getPositionView(), physicalBody.getHeadingRef());
    }

    /** Registers physics and any legacy visual sink; GameState adds authoritative spacecraft membership and WorldPresentation binds client visuals. */
    public SpaceShip spawn() {
        physicsRegistry.bodies.add(physicalBody);
        if (renderables != null) renderables.add(renderable, true);
        return this;
    }

    /** Authoritative registration destination, used to reject binding this component to a competing state registry. */
    public PhysicsRegistry getPhysicsRegistry() { return physicsRegistry; }

    @Override
    public Vec2 getPositionView() {
        return physicalBody.getPosition();
    }
    @Override
    public Angle2D getHeading() {
        return physicalBody.getHeading();
    }

    /** Prepares ship forces; only the physics phase advances physical state. */
    public void updateForces(SpaceShipIntent intent) {
        Vec2 offset = physicalBody.getHeadingRef().rotate(intent.getOffset());
        Vec2 force = intent.getForce();
        
        physicalBody.addForce(force, offset);
    }

}
