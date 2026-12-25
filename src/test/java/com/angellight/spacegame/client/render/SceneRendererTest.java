package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.VisualSnapshot;

class SceneRendererTest {
    @Test
    void depthAndPickingRemainStableAtAstronomicalOffsets() {
        RenderableRegistry registry = new RenderableRegistry();
        SnapshotPresentation presentation = new SnapshotPresentation(registry);
        double far = 1e12;
        Geometry box = new Box(1, 1, 1);
        presentation.apply(List.of(entity(1, new Vec3(far, far, far + 10), box), entity(2, new Vec3(far, far, far), box)));
        Camera camera = new Camera(registry, new WorldScale(10));
        camera.move(new Vec3(far, far, far));
        SceneRenderer renderer = new SceneRenderer();
        renderer.render(registry, camera, 200, 160);
        assertEquals(2, renderer.pick(100, 80));
        assertEquals(-1, renderer.pick(-1, 80));
        BufferedImage image = new BufferedImage(200, 160, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        try { renderer.draw(graphics); } finally { graphics.dispose(); }
        assertTrue(image.getRGB(100, 80) != image.getRGB(0, 0));
    }

    @Test
    void nearPlaneClippingKeepsCrossingTrianglesVisible() {
        RenderableRegistry registry = new RenderableRegistry();
        SnapshotPresentation presentation = new SnapshotPresentation(registry);
        presentation.apply(List.of(entity(3, new Vec3(0, 0, -59.95), new Box(0.1, 0.1, 0.1))));
        Camera camera = new Camera(registry, new WorldScale(10));
        SceneRenderer renderer = new SceneRenderer();
        renderer.render(registry, camera, 200, 160);
        assertEquals(3, renderer.pick(100, 80));
    }

    @Test
    void sharedAncestorKeepsNearbyObjectsPickableBeyondUniverseResolution() {
        var registry = new RenderableRegistry();
        var presentation = new SnapshotPresentation(registry);
        var camera = new Camera(registry, new WorldScale(10));
        var renderer = new SceneRenderer();
        registry.frames().setUniverse(1);
        Vec3 far = new Vec3(1e18, 1e18, 1e18);
        Geometry shape = new Box(0.5, 0.5, 0.5);
        var entries = List.of(framedEntity(2, 1, far, far, shape), framedEntity(3, 2, new Vec3(0, 0, -2), far, shape), framedEntity(4, 2, new Vec3(2, 0, -2), far, shape));
        presentation.apply(entries);
        camera.follow(presentation.find(3));
        renderer.render(registry, camera, 200, 160);
        assertEquals(3, renderer.pick(100, 80));
        assertEquals(4, renderer.pick(120, 80));
        Vec3 hit = renderer.pickSurface(presentation.find(4), 120, 80);
        assertEquals(-0.5, hit.z, 1e-12);

        renderer.setPreview(shape, 2, new Vec3(2, 0, -4), new com.angellight.spacegame.math.Quaternion(), false);
        renderer.render(registry, camera, 200, 160);
        assertEquals(4, renderer.pick(120, 80));
        assertEquals(-0.5, renderer.pickSurface(presentation.find(4), 120, 80).z, 1e-12);
    }

    private static EntitySnapshot framedEntity(long id, long parent, Vec3 local, Vec3 world, Geometry shape) {
        EntitySnapshot entity = entity(id, world, shape);
        var properties = new java.util.HashMap<>(entity.components());
        properties.put(com.angellight.spacegame.snapshot.FrameSnapshot.class, new com.angellight.spacegame.snapshot.FrameSnapshot(parent, SnapshotVector.copyOf(local), new SnapshotRotation(0, 0, 0, 1)));
        return new EntitySnapshot(entity.identity(), entity.context(), properties, entity.orbits());
    }

    private static EntitySnapshot entity(long id, Vec3 position, Geometry shape) {
        SnapshotVector p = SnapshotVector.copyOf(position);
        PhysicsSnapshot physics = new PhysicsSnapshot(1, 1, p, SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, new SnapshotRotation(0, 0, 0, 1), SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, InertiaTensor.diagonal(1,1,1), OptionalDouble.empty());
        VisualSnapshot visual = new VisualSnapshot(shape, Point.ORIGIN, 0xffaabbcc, 0, true, List.of(), List.of());
        return new EntitySnapshot(new EntityIdentity(id, "body"), new SnapshotContext(1, 0, 1, "test"), Map.of(PhysicsSnapshot.class, physics, VisualSnapshot.class, visual), List.of());
    }
}
