package com.angellight.spacegame.world;

import com.angellight.engine.Registry;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.CircleCollider;

/** Owns star systems and delegates their force preparation before the physics phase. */
public class Universe {
    public final Registry<StarSystem> starSystems = new Registry<>();

    /**
     * Finds the nearest celestial surface across all systems, using live double
     * positions and collider radii (geometric radius when collisions are disabled).
     * Signed surface distance favors a containing body; ties retain registration
     * order. Returns null in an empty universe. This query changes no world state.
     */
    public CelestialBody findNearestBody(Vec2 position) {
        java.util.Objects.requireNonNull(position, "position");
        CelestialBody nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (StarSystem system : starSystems) {
            for (CelestialBody body : system.bodies) {
                Vec2 center = body.physicalBody.getPositionRef();
                CircleCollider collider = body.physicalBody.getCollider();
                double radius = collider == null ? body.getRadius() : collider.getRadius();
                double distance = Math.hypot(position.x - center.x, position.y - center.y) - radius;
                if (nearest == null || distance < nearestDistance) {
                    nearest = body;
                    nearestDistance = distance;
                }
            }
        }
        return nearest;
    }

    /** Prepares forces throughout the owned hierarchy without integrating or rendering it. */
    public void updateForces() {
        for (StarSystem starSystem : starSystems) {
            starSystem.updateForces();
        }
    }
}
