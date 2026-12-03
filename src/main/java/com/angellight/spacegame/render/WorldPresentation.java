package com.angellight.spacegame.render;

import java.util.Objects;
import java.util.IdentityHashMap;
import java.util.Map;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;

/** Client-only registration of existing entity views; never creates physical bodies or changes simulation state. */
public final class WorldPresentation {
    private final RenderableRegistry visuals;
    private final Map<Renderable, Boolean> attached = new IdentityHashMap<>();

    public WorldPresentation(RenderableRegistry visuals) {
        this.visuals = Objects.requireNonNull(visuals, "visuals");
    }

    /** New membership is attached at client publication boundaries; duplicate additions preserve follow flags. */
    public void refresh(GameState state, SpaceShip localShip) {
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                for (Renderable visual : body.renderables) attach(visual, false);
            }
        }
        for (SpaceShip ship : state.spacecraft) attach(ship.renderable, ship == localShip);
    }

    /** Removes the visuals owned by this presentation before binding a replacement world. */
    public void detach() {
        for (Renderable visual : attached.keySet()) visuals.remove(visual);
        attached.clear();
    }

    private void attach(Renderable visual, boolean follow) {
        if (attached.put(visual, Boolean.TRUE) == null) visuals.add(visual, follow);
    }
}
