package com.angellight.spacegame.client.render;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.VisualSnapshot;

/** Retained presentation state for one published entity. */
public final class SceneObject implements Renderable, PositionView {
    private EntitySnapshot snapshot;
    private final Vec3 position = new Vec3(0, 0, 0);
    private final Quaternion rotation = new Quaternion();
    private final Bounds bounds = new RenderBounds(this, 0, 0, 0, 0);
    private TriangleMesh mesh;
    private Object geometry;
    private VisualSnapshot visual;

    SceneObject(EntitySnapshot snapshot) { update(snapshot); }
    void update(EntitySnapshot value) {
        snapshot = value;
        var p = value.physics().position();
        position.set(p.x(), p.y(), p.z());
        var q = value.physics().orientation();
        rotation.set(q.x(), q.y(), q.z(), q.w());
        visual = value.component(VisualSnapshot.class).orElse(null);
        if (visual != null && !visual.geometry().equals(geometry)) {
            geometry = visual.geometry();
            mesh = TriangleMesh.build(visual.geometry());
        }
    }
    public long id() { return snapshot.identity().id(); }
    public EntitySnapshot snapshot() { return snapshot; }
    public void position(Vec3 output) { output.set(position); }
    void rotation(Quaternion output) { output.set(rotation); }
    TriangleMesh mesh() { return mesh; }
    VisualSnapshot visual() { return visual; }
    @Override public Bounds getRenderBounds() { return bounds; }
    @Override public float getX() { return (float) position.x; }
    @Override public float getY() { return (float) position.y; }
    @Override public double getXDouble() { return position.x; }
    @Override public double getYDouble() { return position.y; }
}
