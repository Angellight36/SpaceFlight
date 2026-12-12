package com.angellight.spacegame.collision;

import com.angellight.spacegame.geometry.Geometry;

/** Supplies collision geometry in the owning collidable's local coordinate system. */
public interface Collider {
    /** {@return the occupied region used for collision detection} */
    Geometry getGeometry();
}
