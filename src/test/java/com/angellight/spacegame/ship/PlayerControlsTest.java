package com.angellight.spacegame.ship;

import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.util.Set;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.geometry.Position;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.RenderableRegistry;

/** Checks screen gestures, button ownership, stable local attachment points and independent intent snapshots. */
class PlayerControlsTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void timeAccelerationChangesOncePerPressAndClampsAtPause() {
        PlayerControls controls = new PlayerControls();
        KeyboardState keyboard = new KeyboardState();
        assertEquals(1, controls.collectTimeAcceleration(keyboard));
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);
        for (int sample = 0; sample < 20; sample++) {
            assertEquals(2, controls.collectTimeAcceleration(keyboard));
        }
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
        for (int sample = 0; sample < 20; sample++) {
            assertEquals(1, controls.collectTimeAcceleration(keyboard));
        }
    }
    @Test
    void eventTimeAnchorsHandleDraggingAndReclickingBetweenSteps() {
        SpaceShip ship = ship();
        Pilot pilot = new Pilot(new PlayerControls());
        double dragX = 100 + PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS;
        MouseInput.Press press = new MouseInput.Press(2, 0, 100, 100);
        MouseInput drag = new MouseInput(true, 999, 999, dragX, 100, Set.of(MouseButton.SECONDARY), 0, Map.of(MouseButton.SECONDARY, press));
        SpaceShipIntent intent = pilot.collect(ship, drag);
        assertVector(intent.getForce(), PlayerControls.MAX_THRUST_NEWTONS, 0);
        assertVector(intent.getOffset(), 2, 0);
        MouseInput.Press nextPress = new MouseInput.Press(0, 1, dragX, 100);
        MouseInput reclick = new MouseInput(true, 999, 999, dragX, 100, Set.of(MouseButton.SECONDARY), 0, Map.of(MouseButton.SECONDARY, nextPress));
        assertVector(pilot.collect(ship, reclick).getForce(), 0, 0);
        MouseInput moved = new MouseInput(true, -1e12, 1e12, dragX, 0, Set.of(MouseButton.SECONDARY), 0, Map.of(MouseButton.SECONDARY, nextPress));
        assertVector(pilot.collect(ship, moved).getOffset(), 0, 1);
    }
    @Test
    void identicalScreenGesturesIgnoreCameraMovementTrackingZoomAndWorldCoordinates() throws Exception {
        SwingUtilities.invokeAndWait(new CameraGestureCases());
    }

    @Test
    void bothButtonsUseTheSameCappedForceAndConfigurablePixelDistance() {
        for (MouseButton button : new MouseButton[] {MouseButton.PRIMARY, MouseButton.SECONDARY}) {
            SpaceShip ship = ship();
            Pilot pilot = new Pilot(new PlayerControls(200));
            assertVector(pilot.collect(ship, mouse(10, 20, 100, 100, button)).getForce(), 0, 0);
            assertVector(pilot.collect(ship, mouse(-1e12, 1e12, 200, 100, button)).getForce(), PlayerControls.MAX_THRUST_NEWTONS / 2, 0);
            assertVector(pilot.collect(ship, mouse(0, 0, 100, 500, button)).getForce(), 0, -PlayerControls.MAX_THRUST_NEWTONS);
        }
    }

    @Test
    void secondaryClickCapturesShipLocalPointWhilePrimaryIsCentered() {
        SpaceShip ship = ship();
        ship.physicalBody.setPosition(10, 20);
        for (MouseButton button : new MouseButton[] {MouseButton.PRIMARY, MouseButton.SECONDARY}) {
            ship.physicalBody.clearForces();
            ship.physicalBody.setHeading(new Angle2D(Math.PI / 2));
            Pilot pilot = new Pilot(new PlayerControls());
            pilot.collect(ship, mouse(10, 22, 100, 100, button));
            ship.physicalBody.setHeading(new Angle2D(Math.PI));
            SpaceShipIntent intent = pilot.collect(ship, mouse(9999, -9999, 100, 100 - PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS, button));
            assertVector(intent.getForce(), 0, PlayerControls.MAX_THRUST_NEWTONS);
            if (button == MouseButton.SECONDARY) {
                assertVector(intent.getOffset(), 2, 0);
                ship.updateForces(intent);
                assertEquals(-2 * PlayerControls.MAX_THRUST_NEWTONS, ship.physicalBody.getAccumulatedTorque(), 1e-12);
            } else {
                assertVector(intent.getOffset(), 0, 0);
                ship.updateForces(intent);
                assertEquals(0, ship.physicalBody.getAccumulatedTorque(), 1e-12);
            }
        }
    }

    @Test
    void releaseAndUnknownCoordinatesCancelAndTheNextPressReanchors() {
        SpaceShip ship = ship();
        Pilot pilot = new Pilot(new PlayerControls());
        double dragX = 100 + PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS;
        pilot.collect(ship, mouse(0, 0, 100, 100, MouseButton.PRIMARY));
        assertVector(pilot.collect(ship, mouse(0, 0, dragX, 100, MouseButton.PRIMARY)).getForce(), PlayerControls.MAX_THRUST_NEWTONS, 0);
        assertVector(pilot.collect(ship, mouse(0, 0, dragX, 100)).getForce(), 0, 0);
        assertVector(pilot.collect(ship, mouse(0, 0, dragX, 100, MouseButton.PRIMARY)).getForce(), 0, 0);
        assertVector(pilot.collect(ship, new MouseInput(false, 0, 0, Set.of(MouseButton.PRIMARY))).getForce(), 0, 0);
        assertVector(pilot.collect(ship, mouse(0, 0, 600, 100, MouseButton.PRIMARY)).getForce(), 0, 0);
        assertVector(pilot.collect(ship, new MouseInput(true, 1e12, 1e12, Set.of(MouseButton.PRIMARY))).getForce(), 0, 0);
    }

    @Test
    void simultaneousButtonsKeepIndependentAnchorsAndSecondaryTakesPriority() {
        SpaceShip ship = ship();
        Pilot pilot = new Pilot(new PlayerControls());
        double distance = PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS;
        pilot.collect(ship, mouse(0, 0, 100, 100, MouseButton.PRIMARY));
        assertVector(pilot.collect(ship, mouse(0, 0, 100 + distance, 100, MouseButton.PRIMARY)).getForce(), PlayerControls.MAX_THRUST_NEWTONS, 0);
        assertVector(pilot.collect(ship, mouse(0, 0, 100 + distance, 100, MouseButton.PRIMARY, MouseButton.SECONDARY)).getForce(), 0, 0);
        assertVector(pilot.collect(ship, mouse(0, 0, 100 + distance, 100 - distance, MouseButton.PRIMARY, MouseButton.SECONDARY)).getForce(), 0, PlayerControls.MAX_THRUST_NEWTONS);
        double diagonal = PlayerControls.MAX_THRUST_NEWTONS / Math.sqrt(2);
        assertVector(pilot.collect(ship, mouse(0, 0, 100 + distance, 100 - distance, MouseButton.PRIMARY)).getForce(), diagonal, diagonal);
    }

    @Test
    void intentsDoNotExposeOrRetainMutableForceAndOffsetVectors() {
        Vec2 force = new Vec2(4, -6);
        Vec2 offset = new Vec2(2, 3);
        SpaceShipIntent intent = new SpaceShipIntent(force, offset);
        force.x = 500;
        offset.x = 10;
        intent.getForce().y = 500;
        intent.getOffset().y = 10;
        assertVector(intent.getForce(), 4, -6);
        assertVector(intent.getOffset(), 2, 3);
        SpaceShipIntent.NONE.getForce().x = 500;
        assertVector(SpaceShipIntent.NONE.getForce(), 0, 0);
    }

    private static final class CameraGestureCases implements Runnable {
        @Override
        public void run() {
            for (double origin : new double[] {0, 1e12}) {
                for (double scale : new double[] {4e-6, 0.025, 64, 1000}) {
                    for (MouseButton button : new MouseButton[] {MouseButton.PRIMARY, MouseButton.SECONDARY}) {
                        for (boolean freeCamera : new boolean[] {false, true}) {
                            RenderableRegistry visuals = new RenderableRegistry();
                            SpaceShip ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), visuals).spawn();
                            ship.physicalBody.setPosition(origin + 10, -origin + 20);
                            Pilot pilot = new Pilot(new PlayerControls());
                            Camera camera = new Camera(visuals, new WorldScale(scale));
                            WorldView view = new WorldView(new Frame(visuals, new UIRegistry(), camera));
                            view.setSize(800, 600);
                            Position press = view.screenToWorld(410, 310);
                            pilot.collect(ship, mouse(press.getXDouble(), press.getYDouble(), 410, 310, button));
                            if (freeCamera) {
                                camera.pan(1000000, -1000000);
                            }
                            camera.zoom(-3);
                            ship.physicalBody.setPosition(origin + 30, -origin - 40);
                            view.refresh();
                            double dragX = 410 + 0.3 * PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS;
                            double dragY = 310 - 0.4 * PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS;
                            Position drag = view.screenToWorld((float) dragX, (float) dragY);
                            SpaceShipIntent intent = pilot.collect(ship, mouse(drag.getXDouble(), drag.getYDouble(), dragX, dragY, button));
                            assertVector(intent.getForce(), 0.3 * PlayerControls.MAX_THRUST_NEWTONS, 0.4 * PlayerControls.MAX_THRUST_NEWTONS);
                            if (button == MouseButton.PRIMARY) {
                                assertVector(intent.getOffset(), 0, 0);
                            } else {
                                assertVector(intent.getOffset(), press.getXDouble() - (origin + 10), press.getYDouble() - (-origin + 20));
                            }
                        }
                    }
                }
            }
        }
    }

    private static SpaceShip ship() {
        return new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), new RenderableRegistry());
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
    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-12);
        assertEquals(y, actual.y, 1e-12);
    }
}
