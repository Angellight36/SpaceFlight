package com.angellight.spacegame.collision;

import com.angellight.spacegame.physics.PhysicalBody;

/** A physical body that can be explicitly enrolled in geometric collision detection. */
public interface Collidable extends PhysicalBody {
    /** {@return the geometry and local pose used for collision detection} */
    Collider getCollider();
}
