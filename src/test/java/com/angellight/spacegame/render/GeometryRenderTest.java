package com.angellight.spacegame.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ColliderGeometrySnapshot;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.VisualSnapshot;
import com.angellight.spacegame.ui.UIRegistry;

class GeometryRenderTest {
    private static final Color HULL = Color.ORANGE;

    @Test
    void rotatedShapeAndActiveEmitterRoundTripWithoutReplacingCameraTarget() {
        double origin = 0x1.0p40;
        RenderableRegistry registry = new RenderableRegistry();
        SnapshotPresentation presentation = new SnapshotPresentation(registry);
        SnapshotContext initial = new SnapshotContext(1, 1, 1, "empty-space");
        var neutral = entity(initial, origin, 0, 0);
        presentation.apply(List.of(neutral));
        Camera camera = new Camera(registry, new WorldScale(20));
        var followed = presentation.find(9);
        camera.follow(followed);
        var frame = new Frame(registry, new UIRegistry(), camera);
        var level = draw(frame, origin);
        assertEquals(HULL.getRGB(), level.getRGB(74, 60));
        assertEquals(Color.BLACK.getRGB(), level.getRGB(60, 46));

        SnapshotContext update = new SnapshotContext(2, 2, 1, "empty-space");
        var rotated = new WorldSnapshotPacket(update, List.of(entity(update, origin, Math.PI / 2, 1)));
        var decoded = (WorldSnapshotPacket) PacketSerializer.deserialize(PacketSerializer.serialize(rotated));
        assertEquals(rotated, decoded);
        presentation.apply(decoded.entities());
        assertSame(followed, camera.getFollowTarget());
        assertSame(followed, presentation.find(9));

        var up = draw(frame, origin);
        assertEquals(Color.BLACK.getRGB(), up.getRGB(74, 60));
        assertEquals(HULL.getRGB(), up.getRGB(60, 46));
        assertEquals(Color.YELLOW.getRGB(), up.getRGB(60, 75));

        var atOrigin = new SnapshotPresentation(registry);
        presentation.clear();
        atOrigin.apply(List.of(entity(update, 0, Math.PI / 2, 1)));
        var image = draw(frame, 0);
        assertArrayEquals(image.getRGB(0, 0, 120, 120, null, 0, 120), up.getRGB(0, 0, 120, 120, null, 0, 120));
    }

    @Test
    void polygonOverlayDrawsTrueSilhouetteAndClipsAtPublishedContactPlane() {
        SnapshotContext context = new SnapshotContext(3, 3, 1, "empty-space");
        EntitySnapshot host = entity(context, 0, Math.PI / 2, 0);
        var empty = OptionalDouble.empty();
        var offset = new SnapshotVector(0, 0.6);
        var normal = new SnapshotVector(0, 1);
        var zero = SnapshotVector.ZERO;
        var contact = new CollisionSnapshot.Contact(10, true, offset, normal, 0.4, 0, zero, zero, empty, empty, empty);
        var collision = new CollisionSnapshot(1.04, 0.5, false, empty, empty, List.of(contact), Optional.empty(), Optional.empty());
        var geometry = new ColliderGeometrySnapshot(new OrientedBox(1, 0.25), Point.ORIGIN);
        var inspected = new EntitySnapshot(host.identity(), context, Map.of(PhysicsSnapshot.class, host.physics(), CollisionSnapshot.class, collision, ColliderGeometrySnapshot.class, geometry), List.of());
        ContactOverlay overlay = new ContactOverlay(new InspectionSource(inspected));
        overlay.toggle();

        var image = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, 120, 120);
            graphics.translate(60, 60);
            graphics.scale(20, -20);
            overlay.drawWorldAnnotations(graphics, 0, 0, new WorldScale(20));
        } finally {
            graphics.dispose();
        }

        Color cut = new Color(image.getRGB(63, 43));
        Color effective = new Color(image.getRGB(63, 57));
        assertTrue(cut.getRed() > cut.getBlue());
        assertTrue(effective.getBlue() > cut.getBlue());
        assertEquals(Color.BLACK.getRGB(), image.getRGB(70, 43));
    }

    @Test
    void foregroundWorldGeometryRotatesWithTheCamera() {
        RenderableRegistry registry = new RenderableRegistry();
        var visual = new VisualSnapshot(new OrientedBox(1, 0.25), Point.ORIGIN, Color.YELLOW.getRGB(), 0, true, List.of());
        registry.add(new GeometryRenderable(new FixedPosition(), new com.angellight.spacegame.math.Angle2D(), visual));
        Camera camera = new Camera(registry, new WorldScale(20));
        camera.setOrientationRadians(Math.PI / 2);
        Frame frame = new Frame(registry, new UIRegistry(), camera);

        BufferedImage image = draw(frame, 0);

        assertEquals(Color.BLACK.getRGB(), image.getRGB(75, 60));
        assertEquals(Color.YELLOW.getRGB(), image.getRGB(60, 75));
    }

    @Test
    void measuredSeparationUsesHeadingButOrbitClearanceUsesBoundingRadius() {
        var shape = new OrientedBox(1, 0.25);
        var collider = new ColliderGeometrySnapshot(shape, Point.ORIGIN);
        PhysicsSnapshot planet = physics(1e12, 0, 0, 4);
        BodyReference reference = new BodyReference(new EntityIdentity(10, "planet"), planet, 4);
        PhysicsSnapshot aligned = physics(1e12 + 5, 0, 0, shape.boundingRadius());
        PhysicsSnapshot quarterTurn = physics(1e12 + 5, 0, Math.PI / 2, shape.boundingRadius());

        var touching = OrbitalCalculator.calculate(aligned, Optional.of(collider), reference);
        var separated = OrbitalCalculator.calculate(quarterTurn, Optional.of(collider), reference);
        assertEquals(0, touching.surfaceSeparation().orElseThrow(), 1e-12);
        assertEquals(0.75, separated.surfaceSeparation().orElseThrow(), 1e-12);
        assertEquals(touching.prediction().clearanceRadius(), separated.prediction().clearanceRadius());
    }

    private record InspectionSource(EntitySnapshot entity) implements java.util.function.Supplier<EntitySnapshot> {
        @Override public EntitySnapshot get() { return entity; }
    }

    private static EntitySnapshot entity(SnapshotContext context, double x, double heading, double throttle) {
        SnapshotVector zero = SnapshotVector.ZERO;
        var physics = new PhysicsSnapshot(1, 1, new SnapshotVector(x, -x), zero, zero, zero, zero, heading, 0, 0, 0, 0, 1, OptionalDouble.empty());
        var emitter = new VisualSnapshot.Emitter(new Point(-0.55, 0), new Point(1, 0), throttle);
        var visual = new VisualSnapshot(new OrientedBox(1, 0.25), new Point(0, 0), HULL.getRGB(), 8, true, List.of(emitter));
        return new EntitySnapshot(new EntityIdentity(9, "generic"), context, Map.of(PhysicsSnapshot.class, physics, VisualSnapshot.class, visual), List.of());
    }

    private static PhysicsSnapshot physics(double x, double y, double heading, double radius) {
        SnapshotVector zero = SnapshotVector.ZERO;
        return new PhysicsSnapshot(1, 1, new SnapshotVector(x, y), zero, zero, zero, zero, heading, 0, 0, 0, 0, 1, OptionalDouble.of(radius));
    }

    private static BufferedImage draw(Frame frame, double center) {
        BufferedImage image = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, 120, 120);
            graphics.translate(60, 60);
            graphics.scale(20, -20);
            frame.draw(graphics, center, -center);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static final class FixedPosition implements PositionView {
        @Override public float getX() { return 0; }
        @Override public float getY() { return 0; }
        @Override public double getXDouble() { return 0; }
        @Override public double getYDouble() { return 0; }
    }
}
