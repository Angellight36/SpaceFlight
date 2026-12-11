package com.angellight.spacegame.client.render;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.ReferenceFrame;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.StructuralSnapshot;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.CelestialBody;

/** Protects a fixed pixel-space display consuming shared immutable observations without advancing simulation. */
class PhysicsHudTest {
    @Test
    void generatedPlanetEnvironmentsStartWithZeroRelativeMotionAndSurfaceSeparation() {
        for (SimulationEnvironment environment : new SimulationEnvironment[] {SimulationEnvironment.SOLAR_SYSTEM, SimulationEnvironment.SINGLE_PLANET}) {
            GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(environment)), 1, new RenderableRegistry(), new UIRegistry(), new FixedControls(), GameLoop.PHYSICS_SUBSTEPS);
            CelestialBody nearest = loop.getNearestCelestialBody();
            assertEquals(CelestialBody.Kind.PLANET, nearest.getKind());
            var orbit = loop.getPlayerSnapshot().nearestOrbit().orElseThrow();
            var reference = orbit.reference();
            var inertialRelativeVelocity = ReferenceFrame.capture(reference.physics()).getInertialRelativeVelocity(loop.getPlayerSnapshot().physics());
            assertEquals(inertialRelativeVelocity, orbit.prediction().relativeVelocity());
            assertEquals(0, orbit.surfaceSeparation().orElseThrow(), 1e-7);
        }
    }

    @Test
    void forceDisplayStaysBottomRightThroughCameraChangesWithoutAdvancingPhysics() throws Exception {
        SwingUtilities.invokeAndWait(new HudCase());
    }

    @Test
    void integrityLabelUsesSnapshotDamageAndFailureAndExpiresOldHitFeedback() {
        SnapshotContext current = new SnapshotContext(1, 10, 1, "empty-space");
        EntitySnapshot damaged = integritySnapshot(current, 80, 20, 9, false);
        assertEquals("HULL 80.0% | HIT -20.0 pts", PhysicsHud.integrityLabel(damaged));

        SnapshotContext later = new SnapshotContext(2, 16, 1, "empty-space");
        assertEquals("HULL 80.0%", PhysicsHud.integrityLabel(integritySnapshot(later, 80, 20, 9, false)));
        assertEquals("HULL DESTROYED", PhysicsHud.integrityLabel(integritySnapshot(later, 0, 80, 16, true)));
        assertEquals("NO CONTROLLED SHIP", PhysicsHud.integrityLabel(null));
    }

    private static EntitySnapshot integritySnapshot(SnapshotContext context, double integrity, double recentDamage, double damageSeconds, boolean wreck) {
        boolean failed = integrity == 0;
        String damageSource = recentDamage > 0 ? "projectile impact" : "none";
        StructuralSnapshot structural = new StructuralSnapshot(integrity, 100, 1, 1, 2, 2, 0, 10, 0, 0, 0, -1, "none", -1, recentDamage, damageSource, recentDamage > 0 ? damageSeconds : -1, recentDamage > 0 ? 8 : -1, failed, false, failed ? "projectile impact" : "none", failed ? 8 : -1, failed ? context.simulationSeconds() : -1);
        SnapshotVector zero = SnapshotVector.ZERO;
        PhysicsSnapshot physics = new PhysicsSnapshot(1, 1, zero, zero, zero, zero, zero, 0, 0, 0, 0, 0, 1, OptionalDouble.empty());
        return new EntitySnapshot(new EntityIdentity(50, "Ship"), context, Map.of(PhysicsSnapshot.class, physics, ShipSnapshot.class, new ShipSnapshot(SnapshotVector.ZERO, wreck), StructuralSnapshot.class, structural), List.of());
    }

    private static final class HudCase implements Runnable {
        @Override
        public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            UIRegistry ui = new UIRegistry();
            GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE)), 1, visuals, ui, new FixedControls(), GameLoop.PHYSICS_SUBSTEPS);
            loop.getPlayer().physicalBody.getHeadingRef().setAngle(Math.PI / 2);
            loop.step(0.1, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
            Camera camera = loop.getCamera();
            loop.getGrid().setVisible(false);
            WorldView view = new WorldView(new Frame(visuals, ui, camera));
            view.setSize(800, 600);
            Vec2 position = loop.getPlayer().physicalBody.getPosition();
            double omega = loop.getPlayer().physicalBody.getAngularVelocity();
            BufferedImage first = paint(view);
            assertTrue(containsColorNear(first, Color.ORANGE, 518, 249, 55));
            camera.pan(1000000, -1000000);
            camera.zoom(-4);
            view.refresh();
            BufferedImage second = paint(view);
            assertArrayEquals(first.getRGB(442, 210, 346, 378, null, 0, 346), second.getRGB(442, 210, 346, 378, null, 0, 346));
            assertEquals(position.x, loop.getPlayer().physicalBody.getPosition().x);
            assertEquals(position.y, loop.getPlayer().physicalBody.getPosition().y);
            assertEquals(omega, loop.getPlayer().physicalBody.getAngularVelocity());
            assertEquals(0.5, loop.getPlayerForce().y);
            loop.getPlayerForce().y = 999;
            assertEquals(0.5, loop.getPlayerForce().y);
        }
    }
    private static final class FixedControls implements SpaceShipControls {
        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) {
            return new SpaceShipIntent(0.1, ship.getHeading().getTheta());
        }
    }
    private static BufferedImage paint(WorldView view) {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            view.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static boolean containsColorNear(BufferedImage image, Color color, int centerX, int centerY, int radius) {
        for (int y = Math.max(0, centerY - radius); y <= Math.min(image.getHeight() - 1, centerY + radius); y++) {
            for (int x = Math.max(0, centerX - radius); x <= Math.min(image.getWidth() - 1, centerX + radius); x++) {
                if (image.getRGB(x, y) == color.getRGB()) {
                    return true;
                }
            }
        }
        return false;
    }
}
