package com.angellight.spacegame.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.geometry.Position;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;

/** Protects captured gesture mapping, zoom independence, release and time controls. */
class PlayerControlsTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void timeAccelerationChangesOncePerPressAndClampsAtPause() {
        PlayerControls controls = new PlayerControls();
        KeyboardState keyboard = new KeyboardState();
        assertEquals(1, controls.collectTimeAcceleration(keyboard));
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);
        for (int sample = 0; sample < 20; sample++) assertEquals(2, controls.collectTimeAcceleration(keyboard));
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, false);
        controls.collectTimeAcceleration(keyboard);
        for (int sample = 0; sample < 4; sample++) {
            keyboard.setDown(KeyboardKey.CLOSE_BRACKET, true);
            assertEquals(Math.max(0, 1 - sample), controls.collectTimeAcceleration(keyboard));
            keyboard.setDown(KeyboardKey.CLOSE_BRACKET, false);
            controls.collectTimeAcceleration(keyboard);
        }
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);
        assertEquals(1, controls.collectTimeAcceleration(keyboard));
    }

    @Test
    void simultaneousTimeKeysCancelInsteadOfRepeatingAtTheUpdateRate() {
        PlayerControls controls = new PlayerControls();
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);
        keyboard.setDown(KeyboardKey.CLOSE_BRACKET, true);
        for (int sample = 0; sample < 20; sample++) assertEquals(1, controls.collectTimeAcceleration(keyboard));
    }

    @Test
    void sameScreenGestureHasSameIntentAtDifferentPointerAndSpacecraftPositions() {
        for (MouseButton button : new MouseButton[] {MouseButton.PRIMARY, MouseButton.SECONDARY}) {
            SpaceShip firstShip = ship();
            SpaceShip secondShip = ship();
            firstShip.physicalBody.setPosition(-5e8, 3e9);
            secondShip.physicalBody.setPosition(8e12, -7e12);
            firstShip.physicalBody.setHeading(new Angle2D(2.4));
            secondShip.physicalBody.setHeading(new Angle2D(-1.9));
            Pilot first = new Pilot(new PlayerControls(125));
            Pilot second = new Pilot(new PlayerControls(125));
            first.collect(firstShip, mouse(0, 0, 100, 100, button));
            second.collect(secondShip, mouse(1e14, -1e14, 900, 500, button));
            SpaceShipIntent firstIntent = first.collect(firstShip, mouse(0, 0, 160, 20, button));
            SpaceShipIntent secondIntent = second.collect(secondShip, mouse(-1e14, 1e14, 960, 420, button));
            assertEquals(firstIntent, secondIntent);
            assertEquals(0.8, firstIntent.power(), 1e-12);
            assertEquals(Math.atan2(80, 60), firstIntent.desiredHeadingRadians(), 1e-12);
        }
    }

    @Test
    void cameraRotationChangesHeadingButPositionAndZoomDoNotChangeGesturePower() throws Exception {
        SwingUtilities.invokeAndWait(new CameraGestureCases());
    }

    @Test
    void capturedCameraRotationDoesNotChaseTheShipAndIndicatorShowsItsWorldHeading() {
        Camera camera = new Camera(new RenderableRegistry(), new WorldScale(1));
        PlayerControls controls = new PlayerControls(200, 4, camera);
        UIRegistry ui = new UIRegistry();
        ui.register(controls);
        KeyboardState keyboard = new KeyboardState();
        ui.routeMouse(mouse(0, 0, 100, 100, MouseButton.PRIMARY));
        camera.setOrientationRadians(Math.PI / 2);
        ui.routeMouse(mouse(0, 0, 200, 100, MouseButton.PRIMARY));
        SpaceShipIntent intent = controls.collectIntent(keyboard, ship());
        assertEquals(0, intent.desiredHeadingRadians(), 1e-12);

        BufferedImage image = new BufferedImage(260, 220, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            controls.drawScreen(graphics, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }
        assertTrue((image.getRGB(100, 150) >>> 24) != 0);
        assertEquals(0, image.getRGB(150, 100) >>> 24);
    }

    @Test
    void deadZoneAndMouseReleaseClearTheFlightRequest() {
        SpaceShip ship = ship();
        Pilot pilot = new Pilot(new PlayerControls(100, 8, null));
        assertEquals(SpaceShipIntent.NONE, pilot.collect(ship, mouse(0, 0, 400, 300, MouseButton.PRIMARY)));
        assertEquals(SpaceShipIntent.NONE, pilot.collect(ship, mouse(0, 0, 407, 300, MouseButton.PRIMARY)));
        SpaceShipIntent active = pilot.collect(ship, mouse(0, 0, 450, 300, MouseButton.PRIMARY));
        assertTrue(active.power() > 0);
        assertEquals(SpaceShipIntent.NONE, pilot.collect(ship, mouse(0, 0, 450, 300)));
    }

    @Test
    void captureIndicatorDrawsOnlyTheRequestedCappedScreenVector() {
        PlayerControls controls = new PlayerControls(100, 5, null);
        UIRegistry ui = new UIRegistry();
        ui.register(controls);
        ui.routeMouse(mouse(0, 0, 20, 20, MouseButton.PRIMARY));
        ui.routeMouse(mouse(0, 0, 250, 20, MouseButton.PRIMARY));
        BufferedImage image = new BufferedImage(300, 80, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            controls.drawScreen(graphics, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }
        int coloredPixels = 0;
        for (int x = 16; x < 130; x++) if ((image.getRGB(x, 20) >>> 24) != 0) {
            coloredPixels++;
        }
        assertTrue(coloredPixels > 70);
        assertEquals(0, image.getRGB(140, 20) >>> 24);
    }

    private static SpaceShip ship() {
        return new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), new RenderableRegistry());
    }

    private static final class CameraGestureCases implements Runnable {
        @Override
        public void run() {
            for (double orientation : new double[] {0, Math.PI / 2, -1.1}) {
                for (double scale : new double[] {4e-6, 0.025, 64, 1000}) {
                    for (boolean locked : new boolean[] {false, true}) {
                        RenderableRegistry visuals = new RenderableRegistry();
                        SpaceShip ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), visuals).spawn();
                        ship.physicalBody.setPosition(1e12, -1e12);
                        ship.physicalBody.setHeading(new Angle2D(orientation));
                        ship.physicalBody.setAngularVelocity(0.75);
                        Camera camera = new Camera(visuals, new WorldScale(scale));
                        camera.setOrientationRadians(orientation);
                        if (locked) {
                            camera.lockOrientationTo(ship.renderable);
                        }
                        WorldView view = new WorldView(new Frame(visuals, new UIRegistry(), camera));
                        view.setSize(800, 600);
                        Position press = view.screenToWorld(410, 310);
                        Pilot pilot = new Pilot(new PlayerControls(camera));
                        pilot.collect(ship, mouse(press.getXDouble(), press.getYDouble(), 410, 310, MouseButton.PRIMARY));
                        camera.pan(2000, -3000);
                        camera.zoom(-2);
                        ship.physicalBody.setPosition(-1e12, 2e12);
                        view.refresh();
                        double dragX = 470;
                        double dragY = 230;
                        Position drag = view.screenToWorld((float) dragX, (float) dragY);
                        SpaceShipIntent intent = pilot.collect(ship, mouse(drag.getXDouble(), drag.getYDouble(), dragX, dragY, MouseButton.PRIMARY));
                        assertEquals(0.5, intent.power(), 1e-12);
                        assertEquals(Math.atan2(80, 60) + orientation, intent.desiredHeadingRadians(), 1e-12);
                        assertEquals(0, intent.headingReferenceAngularVelocity(), 1e-12);
                    }
                }
            }
        }
    }

    private static final class Pilot {
        private final UIRegistry ui = new UIRegistry();
        private final KeyboardState keyboard = new KeyboardState();
        private final PlayerControls controls;

        private Pilot(PlayerControls controls) {
            this.controls = controls;
            ui.register(controls);
        }

        private SpaceShipIntent collect(SpaceShip ship, MouseInput mouse) {
            ui.routeMouse(mouse);
            return controls.collectIntent(keyboard, ship);
        }
    }

    private static MouseInput mouse(double worldX, double worldY, double screenX, double screenY, MouseButton... buttons) {
        return new MouseInput(true, worldX, worldY, screenX, screenY, Set.of(buttons));
    }
}
