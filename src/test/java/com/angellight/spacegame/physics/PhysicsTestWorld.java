package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.Universe;

final class PhysicsTestWorld {
    final IDGenerator ids = new IDGenerator();
    final IdentityRegistry identities = new IdentityRegistry();
    final Registry<PhysicalBody> bodies = new Registry<>(PhysicalBody.class);
    final Universe universe = new Universe(ids, identities, new Registry<>(CelestialBody.class), bodies, new Registry<>(Collidable.class));

    void spawn(TestPhysicalBody body) {
        spawn(body, universe.getID());
    }

    void spawn(TestPhysicalBody body, com.angellight.spacegame.ID parentID) {
        identities.register(body);
        body.setParentIDRaw(parentID, identities);
        body.bindIdentityRegistry(identities);
        body.spawn(bodies);
    }
}
