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
    private final GameState state;
    private final RenderableRegistry visuals;
    private final SpaceShip localShip;
    private final Map<Renderable, Boolean> attached = new IdentityHashMap<>();

    public WorldPresentation(GameState state, RenderableRegistry visuals, long localPlayer) {
        this.state = Objects.requireNonNull(state, "state");
        this.visuals = Objects.requireNonNull(visuals, "visuals");
        localShip = state.getPlayer(localPlayer).spacecraft();
    }

    /** New membership is attached at client publication boundaries; duplicate additions preserve follow flags. */
    public void refresh() {
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                for (Renderable visual : body.renderables) attach(visual, false);
            }
        }
        for (SpaceShip ship : state.spacecraft) attach(ship.renderable, ship == localShip);
    }

    private void attach(Renderable visual, boolean follow) {
        if (attached.put(visual, Boolean.TRUE) == null) visuals.add(visual, follow);
    }
}
