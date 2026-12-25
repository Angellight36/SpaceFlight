package com.angellight.spacegame.client.camera;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.SceneObject;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Presentation-only camera looking along its local positive Z axis. */
public final class Camera implements PositionView {
    public static final double FOCAL_PIXELS = 600;
    private final RenderableRegistry renderables;
    private final Bounds bounds = new RenderBounds(this, 0, 0, 0, 0);
    private final Vec3 focus = new Vec3(0, 0, 0);
    private final Quaternion orientation = new Quaternion();
    private WorldScale scale;
    private SceneObject target;
    private boolean following;

    public Camera(RenderableRegistry renderables, WorldScale scale) {
        this.renderables = renderables;
        setWorldScale(scale);
    }

    public WorldScale getWorldScale() { return scale; }
    public void setWorldScale(WorldScale scale) {
        double value = scale.getPixelsPerWorldUnit();
        if (!(value >= 1e-12 && value <= 1000)) throw new IllegalArgumentException("Invalid camera scale");
        this.scale = scale;
    }
    public double distance() { return FOCAL_PIXELS / scale.getPixelsPerWorldUnit(); }
    public Bounds getFollowBounds() { return bounds; }
    public void getFocus(Vec3 output) {
        if (following && target != null && renderables.contains(target)) target.position(output);
        else {
            if (following) target = null;
            following = false;
            output.set(focus);
        }
    }
    public void getOrientation(Quaternion output) { output.set(orientation); }
    public void setOrientation(Quaternion value) { orientation.set(value); }
    public Renderable getFollowTarget() { return following && renderables.contains(target) ? target : null; }
    public boolean isFollowing() { return getFollowTarget() != null; }
    public void follow(Renderable value) {
        if (!(value instanceof SceneObject object) || !renderables.contains(object)) throw new IllegalArgumentException("Unknown camera target");
        target = object;
        following = true;
        object.position(focus);
    }
    public void toggleFollow() {
        if (following) {
            getFocus(focus);
            following = false;
        } else if (target != null && renderables.contains(target)) follow(target);
        else for (Renderable object : renderables) { follow(object); break; }
    }
    public void cycle(int direction) {
        SceneObject first = null, last = null, previous = null, next = null;
        boolean found = false;
        for (Renderable value : renderables) {
            SceneObject object = (SceneObject) value;
            if (first == null) first = object;
            if (found && next == null) next = object;
            if (object == target) { found = true; previous = last; }
            last = object;
        }
        SceneObject selected = direction > 0 ? (next == null ? first : next) : (previous == null ? last : previous);
        if (selected != null) follow(selected);
    }
    /** Moves the focus in camera axes and releases positional tracking. */
    public void move(Vec3 local) {
        getFocus(focus);
        following = false;
        Vec3 offset = orientation.rotate(local);
        focus.set(focus.x + offset.x, focus.y + offset.y, focus.z + offset.z);
    }
    public void zoom(double wheel) {
        if (!Double.isFinite(wheel)) return;
        double value = scale.getPixelsPerWorldUnit() * Math.pow(1.2, -wheel);
        setWorldScale(new WorldScale(Math.max(1e-12, Math.min(1000, value))));
    }
    @Override public float getX() { return (float) getXDouble(); }
    @Override public float getY() { return (float) getYDouble(); }
    @Override public double getXDouble() { Vec3 p = new Vec3(0, 0, 0); getFocus(p); return p.x; }
    @Override public double getYDouble() { Vec3 p = new Vec3(0, 0, 0); getFocus(p); return p.y; }
}
