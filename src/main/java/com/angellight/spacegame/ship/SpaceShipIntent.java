package com.angellight.spacegame.ship;

import com.angellight.spacegame.math.Vec2;

/** Immutable world-axis force and ship-local application offset, both in SI units. */
public final class SpaceShipIntent {
    public static final SpaceShipIntent NONE = new SpaceShipIntent(new Vec2(0, 0), new Vec2(0, 0));
    private final Vec2 force;
    private final Vec2 offset;

    /** Copies force in newtons and a body-local offset in meters; the ship rotates that offset each substep. */
    public SpaceShipIntent(Vec2 force, Vec2 offset) {
        this.force = new Vec2(force.x, force.y);
        this.offset = new Vec2(offset.x, offset.y);
    }

    public Vec2 getForce() {
        return new Vec2(force.x, force.y);
    }

    public Vec2 getOffset() {
        return new Vec2(offset.x, offset.y);
    }
}
