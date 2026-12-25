package com.angellight.spacegame.client.render;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import com.angellight.engine.Registry;
import com.angellight.engine.render.Renderable;

/**
 * Registers visuals and caches the first one marked as the camera follow target.
 * Membership and follow flags use identity. Changes belong on the simulation/EDT
 * thread; finish iterating before adding or removing visuals.
 */
public final class RenderableRegistry implements Iterable<Renderable> {
    private final Registry<Renderable> renderables = new Registry<>();
    private final Map<Renderable, Boolean> followFlags = new IdentityHashMap<>();
    private final SceneFrames frames = new SceneFrames();
    private SceneRenderer renderer;
    public SceneFrames frames() { return frames; }
    void setRenderer(SceneRenderer value) { renderer = value; }
    public SceneRenderer renderer() { return renderer; }
    private boolean followTargetDirty = true;
    private Renderable cachedFollowTarget;

    /**
     * Checks membership by identity without changing follow selection.
     *
     * @param renderable client visual identified by its object instance
     * @return {@code true} if that visual instance is registered
     */
    public boolean contains(Renderable renderable) {
        return followFlags.containsKey(renderable);
    }

    /**
     * Registers a visual without selecting it for camera following.
     *
     * @param renderable client visual identified by its object instance
     * @return {@code true} if this call registered a new instance
     */
    public boolean add(Renderable renderable) {
        return add(renderable, false);
    }

    /**
     * Registers a visual and its initial follow flag; duplicate registration leaves it unchanged.
     *
     * @param renderable client visual identified by its object instance
     * @param followTarget whether to mark the visual as eligible for the registry's default follow selection
     * @return {@code true} if this call registered a new instance
     */
    public boolean add(Renderable renderable, boolean followTarget) {
        if (!renderables.add(renderable)) {
            return false;
        }
        followFlags.put(renderable, followTarget);
        followTargetDirty = true;
        return true;
    }

    /**
     * Removes a visual and its follow flag, invalidating any cached selection.
     *
     * @param renderable client visual identified by its object instance
     * @return {@code true} if a registered instance was removed
     */
    public boolean remove(Renderable renderable) {
        if (!renderables.remove(renderable)) {
            return false;
        }
        followFlags.remove(renderable);
        followTargetDirty = true;
        return true;
    }

    /**
     * Changes a registered visual's follow flag; registration order breaks ties.
     *
     * @param renderable client visual identified by its object instance
     * @param followTarget whether to mark the visual as eligible for the registry's default follow selection
     */
    public void setFollowTarget(Renderable renderable, boolean followTarget) {
        Boolean previous = followFlags.get(renderable);
        if (previous == null) {
            throw new IllegalArgumentException("Register the renderable before changing its follow flag.");
        }
        if (previous.booleanValue() == followTarget) {
            return;
        }
        followFlags.put(renderable, followTarget);
        followTargetDirty = true;
    }

    /** {@return the first marked visual, or null; rescans only after membership or flags change} */
    public Renderable getFollowTarget() {
        if (followTargetDirty) {
            cachedFollowTarget = null;

            for (Renderable renderable : renderables) {
                if (followFlags.get(renderable)) {
                    cachedFollowTarget = renderable;
                    break;
                }
            }

            followTargetDirty = false;
        }

        return cachedFollowTarget;
    }

    @Override
    public Iterator<Renderable> iterator() {
        return renderables.iterator();
    }
}
