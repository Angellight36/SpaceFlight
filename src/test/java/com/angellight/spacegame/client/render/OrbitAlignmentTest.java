package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.inspection.InspectionObservation;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.VisualSnapshot;
import com.angellight.spacegame.client.ui.UIRegistry;

/** Exercises the actual snapshot, inspection, camera and Java2D presentation path together. */
class OrbitAlignmentTest {
    private static final EntityIdentity SHIP = new EntityIdentity(3, "ship");
    private static final double SCALE = 12;
    private static final int SIZE = 600;

    @Test
    void capturedReferenceAxesAndCameraRotationKeepPathAndTangentOnTheRenderedShip() {
        for (double world : new double[] {0, 1e12}) {
            for (double heading : new double[] {0, 0.7, 2.4}) {
                for (double cameraAngle : new double[] {0, -0.8, heading}) {
                    Fixture fixture = new Fixture(publication(1, world, heading, 1));
                    fixture.inspection.relativeTo(1);
                    fixture.camera.setOrientationRadians(cameraAngle);
                    assertAligned(fixture, world, -world);
                    fixture.camera.lockOrientationTo(fixture.presentation.find(1));
                    assertAligned(fixture, world, -world);
                    fixture.camera.follow(fixture.presentation.find(SHIP.id()));
                    assertAligned(fixture, fixture.camera.getX(), fixture.camera.getY());
                }
            }
        }
    }

    @Test
    void remoteRetrogradeAndEscapePathsKeepTheirInertialTangentInRotatingViews() {
        for (double speedFactor : new double[] {-1, 2}) {
            List<EntitySnapshot> entities = publication(1, 1e12, 1.2, 1, speedFactor);
            WorldSnapshotPacket packet = new WorldSnapshotPacket(entities.get(0).context(), entities);
            WorldSnapshotPacket restored = (WorldSnapshotPacket) PacketSerializer.deserialize(PacketSerializer.serialize(packet));
            Fixture fixture = new Fixture(restored.entities());
            fixture.camera.setOrientationRadians(-0.5);
            assertAligned(fixture, 1e12, -1e12);
        }
    }

    @Test
    void apsisMarkersShareThePathTransformWhileLabelsRemainUpright() {
        BufferedImage baseline = null;
        for (double referenceHeading : new double[] {0, 0.7, 2.4}) {
            for (double worldRotation : new double[] {0, 0.9, -1.8}) {
                SnapshotContext context = new SnapshotContext(1, 1, 1, "test");
                double cosine = Math.cos(worldRotation);
                double sine = Math.sin(worldRotation);
                PhysicsSnapshot primary = physics(100 / com.angellight.spacegame.physics.Constants.GravitationalConstant, SnapshotVector.ZERO, SnapshotVector.ZERO, referenceHeading, 0.5, 1);
                PhysicsSnapshot body = physics(1, new SnapshotVector(10 * cosine, 10 * sine), new SnapshotVector(-Math.sqrt(12) * sine, Math.sqrt(12) * cosine), 0, 0, 0.1);
                EntitySnapshot planet = celestial(1, context, primary);
                var orbit = OrbitalCalculator.calculate(body, BodyReference.from(planet));
                EntitySnapshot ship = new EntitySnapshot(SHIP, context, Map.of(PhysicsSnapshot.class, body), List.of(orbit));
                Fixture fixture = new Fixture(List.of(planet, ship));
                fixture.camera.setOrientationRadians(worldRotation);
                fixture.frame.getFrame();
                BufferedImage image = paint(fixture.overlayFrame, 0, 0);
                assertTrue(hasOrbitPixel(image, 120, 0, 1), "Periapsis marker must be centered at the rendered periapsis");
                assertTrue(hasOrbitPixel(image, -180, 0, 1), "Apoapsis marker must be centered at the rendered apoapsis");
                if (baseline == null) {
                    baseline = image;
                }
                // Rotate the world and camera together: glyphs must retain the same screen pose.
                assertLabelMatches(baseline, image, 428);
                assertLabelMatches(baseline, image, 128);
            }
        }
    }

    private static void assertLabelMatches(BufferedImage expected, BufferedImage actual, int x) {
        int[] first = expected.getRGB(x, 277, 145, 18, null, 0, 145);
        int[] second = actual.getRGB(x, 277, 145, 18, null, 0, 145);
        int ink = 0;
        int changed = 0;
        for (int i = 0; i < first.length; i++) {
            int expectedGreen = (first[i] >> 8) & 255;
            int actualGreen = (second[i] >> 8) & 255;
            if (expectedGreen > 60) {
                ink++;
            }
            if (Math.abs(expectedGreen - actualGreen) > 20) {
                changed++;
            }
        }
        assertTrue(ink > 50, "The screen region must contain a visible altitude label");
        assertTrue(changed <= 10, "Labels must keep their screen pose, allowing small Java2D antialiasing differences");
    }

    @Test
    void automaticNearestReferenceAndNewPublicationsRefreshOriginAndOrientationTogether() {
        Fixture fixture = new Fixture(publication(1, 1e12, 0.8, 1));
        for (int update = 1; update <= 3; update++) {
            long nearest = update % 2 == 0 ? 2 : 1;
            double world = 1e12 + update * 100;
            fixture.source.entities = publication(update, world, 0.8 * update, nearest);
            fixture.presentation.apply(fixture.source.entities);
            fixture.camera.lockOrientationTo(fixture.presentation.find(nearest));
            fixture.inspection.relativeToNearest();
            assertAligned(fixture, world, -world);
            EntitySnapshot observation = fixture.observation.get();
            assertEquals(update, observation.context().update());
            assertEquals(nearest, observation.inspectedOrbit().orElseThrow().reference().identity().id());
        }
    }

    private static void assertAligned(Fixture fixture, double cameraX, double cameraY) {
        fixture.frame.getFrame();
        EntitySnapshot ship = fixture.observation.get();
        PhysicsSnapshot reference = ship.inspectedOrbit().orElseThrow().reference().physics();
        double angle = fixture.camera.getOrientationRadians();
        SnapshotVector offset = new SnapshotVector(ship.physics().position().x() - cameraX, ship.physics().position().y() - cameraY);
        SnapshotVector pixel = screen(offset, angle);
        SnapshotVector velocity = screen(new SnapshotVector(ship.physics().velocity().x() - reference.velocity().x(), ship.physics().velocity().y() - reference.velocity().y()), angle);
        double length = velocity.length();
        SnapshotVector tangent = new SnapshotVector(velocity.x() / length, velocity.y() / length);

        BufferedImage overlay = paint(fixture.overlayFrame, cameraX, cameraY);
        assertTrue(hasOrbitPixel(overlay, pixel.x(), pixel.y(), 1.5), "Orbit misses displayed ship: reference heading=" + reference.heading() + ", camera=" + angle);
        boolean bound = ship.inspectedOrbit().orElseThrow().prediction().elements().orElseThrow().bound();
        for (double distance : bound ? new double[] {-8, 8} : new double[] {8}) {
            assertTrue(hasOrbitPixel(overlay, pixel.x() + distance * tangent.x(), pixel.y() + distance * tangent.y(), 1.7), "Orbit tangent must match inertial relative velocity in the displayed axes");
        }

        BufferedImage composed = paint(fixture.frame, cameraX, cameraY);
        assertEquals(Color.YELLOW.getRGB(), composed.getRGB((int) Math.round(SIZE / 2d + pixel.x()), (int) Math.round(SIZE / 2d + pixel.y())));
        SnapshotVector planetPixel = screen(new SnapshotVector(reference.position().x() - cameraX, reference.position().y() - cameraY), angle);
        Color planet = new Color(composed.getRGB((int) Math.round(SIZE / 2d + planetPixel.x()), (int) Math.round(SIZE / 2d + planetPixel.y())));
        assertTrue(planet.getBlue() > planet.getRed() * 1.5 && planet.getBlue() > planet.getGreen() * 1.5, "Reference center must match the rendered planet center");
    }

    private static SnapshotVector screen(SnapshotVector world, double cameraAngle) {
        double cosine = Math.cos(cameraAngle);
        double sine = Math.sin(cameraAngle);
        return new SnapshotVector(SCALE * (world.x() * cosine + world.y() * sine), SCALE * (world.x() * sine - world.y() * cosine));
    }

    private static boolean hasOrbitPixel(BufferedImage image, double x, double y, double tolerance) {
        double centerX = SIZE / 2d + x;
        double centerY = SIZE / 2d + y;
        for (int px = (int) Math.floor(centerX - tolerance); px <= Math.ceil(centerX + tolerance); px++) {
            for (int py = (int) Math.floor(centerY - tolerance); py <= Math.ceil(centerY + tolerance); py++) {
                if (px < 0 || py < 0 || px >= SIZE || py >= SIZE) {
                    continue;
                }
                Color color = new Color(image.getRGB(px, py));
                if (color.getGreen() > 60 && color.getGreen() > color.getRed() * 1.5) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BufferedImage paint(Frame frame, double cameraX, double cameraY) {
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, SIZE, SIZE);
            graphics.translate(SIZE / 2d, SIZE / 2d);
            graphics.scale(SCALE, -SCALE);
            frame.draw(graphics, cameraX, cameraY);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static List<EntitySnapshot> publication(long update, double world, double heading, long nearest) {
        return publication(update, world, heading, nearest, 1);
    }

    private static List<EntitySnapshot> publication(long update, double world, double heading, long nearest, double speedFactor) {
        SnapshotContext context = new SnapshotContext(update, update, 1, "test");
        SnapshotVector origin = new SnapshotVector(world, -world);
        SnapshotVector translation = new SnapshotVector(30, -20);
        PhysicsSnapshot primary = physics(100 / com.angellight.spacegame.physics.Constants.GravitationalConstant, origin, translation, heading, 0.5, 1);
        PhysicsSnapshot distant = physics(primary.mass(), new SnapshotVector(world + 1000, -world + 1000), translation, -heading, -0.3, 1);
        PhysicsSnapshot body = physics(1, new SnapshotVector(world + 12, -world + 7), new SnapshotVector(30 + speedFactor, -20 + 2 * speedFactor), 0.2, 0, 0.1);
        EntitySnapshot near = celestial(nearest, context, primary);
        EntitySnapshot far = celestial(3 - nearest, context, distant);
        var orbit = OrbitalCalculator.calculate(body, BodyReference.from(near));
        var farOrbit = OrbitalCalculator.calculate(body, BodyReference.from(far));
        var visual = new VisualSnapshot(new OrientedBox(0.3, 0.2), Point.ORIGIN, Color.YELLOW.getRGB(), 0, true, List.of());
        EntitySnapshot ship = new EntitySnapshot(SHIP, context, Map.of(PhysicsSnapshot.class, body, VisualSnapshot.class, visual), List.of(orbit, farOrbit));
        return List.of(near, far, ship);
    }

    private static EntitySnapshot celestial(long id, SnapshotContext context, PhysicsSnapshot physics) {
        var visual = new VisualSnapshot(new Circle(1), Point.ORIGIN, Color.BLUE.getRGB(), 0, false, List.of());
        return new EntitySnapshot(new EntityIdentity(id, "planet"), context, Map.of(PhysicsSnapshot.class, physics, VisualSnapshot.class, visual), List.of());
    }

    private static PhysicsSnapshot physics(double mass, SnapshotVector position, SnapshotVector velocity, double heading, double angularVelocity, double radius) {
        return new PhysicsSnapshot(mass, mass, position, velocity, SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, heading, angularVelocity, 0, 0, angularVelocity, 1, OptionalDouble.of(radius));
    }

    private static final class Publication implements Supplier<List<EntitySnapshot>> {
        private List<EntitySnapshot> entities;
        private Publication(List<EntitySnapshot> entities) { this.entities = entities; }
        @Override public List<EntitySnapshot> get() { return entities; }
    }

    private static final class Fixture {
        private final Publication source;
        private final EntityInspection inspection;
        private final InspectionObservation observation;
        private final SnapshotPresentation presentation;
        private final Camera camera;
        private final Frame frame;
        private final Frame overlayFrame;

        private Fixture(List<EntitySnapshot> entities) {
            source = new Publication(entities);
            inspection = new EntityInspection(source, SHIP);
            observation = new InspectionObservation(inspection);
            UIRegistry ui = new UIRegistry();
            ui.register(observation);
            ui.register(new OrbitOverlay(observation));
            RenderableRegistry renderables = new RenderableRegistry();
            presentation = new SnapshotPresentation(renderables);
            presentation.apply(entities);
            camera = new Camera(renderables, new WorldScale(SCALE));
            frame = new Frame(renderables, ui, camera);
            overlayFrame = new Frame(new RenderableRegistry(), ui, camera);
        }
    }
}
