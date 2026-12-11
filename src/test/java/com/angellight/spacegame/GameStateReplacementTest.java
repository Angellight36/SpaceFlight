package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.inspection.InspectionPanel;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.MousePosition;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

class GameStateReplacementTest {
    private static final double DT = 0.125;
    private static final int SUBSTEPS = 8;

    @Test
    void repeatedLoadsReplaceVisualsAndInspectionWithinTheExistingRuntime() {
        GameState solar = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        Desktop desktop = new Desktop(solar);
        var camera = desktop.loop.getCamera();
        var bounds = desktop.frame.getFollowTarget();
        var inspection = desktop.loop.getInspection();
        var oldShip = desktop.loop.getPlayer();
        EntitySnapshot planet = desktop.loop.getEntitySnapshot(desktop.loop.getNearestCelestialBody().physicalBody).orElseThrow();
        inspection.observe(planet.identity().id());
        inspection.relativeTo(desktop.loop.getPlayerSnapshot().identity().id());
        inspection.setDetailedForcesEnabled(true);
        inspection.setDiagnosticRefreshHz(0.1);
        assertEquals(planet.identity(), inspection.getForceBreakdown().orElseThrow().observed());
        desktop.paint();

        GameState empty = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        empty.getPlayer(1).spacecraft().physicalBody.setPosition(1500, -2500);
        desktop.loop.requestStateReplacement(empty);
        assertSame(solar, desktop.states.getCurrentGameState());
        assertEquals(0, desktop.states.getRevision());
        desktop.step(pointer(300));

        assertSame(empty, desktop.states.getCurrentGameState());
        assertEquals(1, desktop.states.getRevision());
        assertSame(camera, desktop.loop.getCamera());
        assertSame(bounds, desktop.frame.getFollowTarget());
        assertSame(inspection, desktop.loop.getInspection());
        assertSame(empty.getPlayer(1).spacecraft().renderable, camera.getFollowTarget());
        assertEquals(1500, bounds.getCenterXDouble());
        assertEquals(-2500, bounds.getCenterYDouble());
        assertEquals(empty.getEnvironment().getInitialPixelsPerWorldUnit(), desktop.frame.getWorldScale().getPixelsPerWorldUnit());
        assertEquals(1, desktop.visualCount());
        assertFalse(desktop.visuals.contains(oldShip.renderable));
        assertTrue(desktop.loop.getEntitySnapshot(oldShip.physicalBody).isEmpty());
        assertEquals(desktop.loop.getPlayerSnapshot().identity(), inspection.get().identity());
        assertEquals(EntityInspection.ReferenceMode.AUTOMATIC, inspection.getReferenceMode());
        assertTrue(inspection.getReferenceBody().isEmpty());
        assertTrue(inspection.isDetailedForcesEnabled());
        assertEquals(0.1, inspection.getDiagnosticRefreshHz());
        assertEquals(inspection.get().identity(), inspection.getForceBreakdown().orElseThrow().observed());
        desktop.paint();

        String text = save(solar);
        for (int load = 0; load < 3; load++) {
            GameState restored = restore(text);
            var previous = desktop.loop.getPlayer();
            desktop.loop.requestStateReplacement(restored);
            desktop.step(pointer(300));
            assertEquals(2 + load, desktop.states.getRevision());
            assertEquals(4, desktop.visualCount());
            assertFalse(desktop.visuals.contains(previous.renderable));
            assertSame(restored.getPlayer(1).spacecraft().renderable, camera.getFollowTarget());
            assertEquals(desktop.loop.getPlayerSnapshot().identity(), inspection.get().identity());
            desktop.paint();
        }
    }

    @Test
    void invalidCandidatesLeaveTheRevisionAndRunningGameIntact() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        Desktop desktop = new Desktop(original);
        GameState missing = new GameState(SimulationEnvironment.EMPTY_SPACE);
        GameState unregistered = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        unregistered.physics.bodies.remove(unregistered.getPlayer(1).spacecraft().physicalBody);

        assertThrows(IllegalArgumentException.class, new Request(desktop.loop, missing));
        assertThrows(IllegalArgumentException.class, new Request(desktop.loop, unregistered));
        desktop.step(pointer(300));

        assertSame(original, desktop.states.getCurrentGameState());
        assertEquals(0, desktop.states.getRevision());
        assertEquals(DT, original.getSimulationSeconds());
        assertEquals(1, desktop.visualCount());
        assertSame(original.getPlayer(1).spacecraft().renderable, desktop.loop.getCamera().getFollowTarget());
    }

    @Test
    void restoredWorldContinuesExactlyLikeAnIndependentHeadlessSimulation() {
        GameState original = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        Desktop desktop = new Desktop(original);
        desktop.step(pointer(300));
        String before = save(original);
        GameState restored = restore(before);
        GameState expected = restore(before);
        GameSimulation headless = new GameSimulation(expected);
        desktop.loop.requestStateReplacement(restored);
        desktop.step(pointer(300));
        assertEquals(before, save(restored));
        assertEquals(DT, desktop.loop.getPlayerSnapshot().context().simulationSeconds());

        for (int step = 0; step < 3; step++) {
            desktop.step(pointer(300));
            headless.advance(DT, SUBSTEPS, Map.of(1L, SpaceShipIntent.NONE));
            assertEquals(save(expected), save(restored));
        }
        assertEquals(before, save(original));
    }

    @Test
    void heldDifferentialThrustAndItsPressAnchorDoNotCarryAcrossLoad() {
        Desktop desktop = new Desktop(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE));
        MouseInput.Press oldPress = new MouseInput.Press(0, 1, 300, 300);
        desktop.step(secondary(300, oldPress));
        desktop.step(new MouseInput(true, 0, 0, 400, 250, Set.of(MouseButton.SECONDARY), 0, Map.of(MouseButton.SECONDARY, oldPress)));
        assertTrue(desktop.loop.getPlayerThrust().x > 0);
        assertNotEquals(0, desktop.loop.getPlayer().physicalBody.getAngularVelocity());

        GameState loaded = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        desktop.loop.requestStateReplacement(loaded);
        desktop.step(secondary(400, oldPress));
        desktop.step(secondary(500, oldPress));
        assertEquals(0, desktop.loop.getPlayerThrust().x);
        assertEquals(0, desktop.loop.getPlayerForce().x);
        assertEquals(0, desktop.loop.getPlayer().physicalBody.getVelocity().x);
        assertEquals(0, desktop.loop.getPlayer().physicalBody.getAngularVelocity());

        desktop.step(pointer(500));
        MouseInput.Press newPress = new MouseInput.Press(0, 0, 400, 300);
        desktop.step(secondary(400, newPress));
        desktop.step(secondary(500, newPress));
        assertTrue(desktop.loop.getPlayer().physicalBody.getVelocity().x > 0);
        assertEquals(0, desktop.loop.getPlayer().physicalBody.getAngularVelocity());
    }

    @Test
    void pointerRoutingWaitsForTheDesktopViewportToRefresh() throws Exception {
        Desktop desktop = new Desktop(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE));
        PointerProbe probe = new PointerProbe();
        desktop.ui.register(probe);
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                desktop.loop.requestStateReplacement(GameInitializer.create(SimulationEnvironment.SINGLE_PLANET));
                desktop.step(pointer(300));
                desktop.step(pointer(320));
                assertEquals(0, probe.moves);
            }
        });
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                desktop.step(pointer(340));
                assertEquals(1, probe.moves);
            }
        });
    }

    private static MouseInput pointer(double x) {
        return new MouseInput(true, 0, 0, x, 300, Set.of());
    }

    private static MouseInput secondary(double x, MouseInput.Press press) {
        return new MouseInput(true, 0, 1, x, 300, Set.of(MouseButton.SECONDARY), 0, Map.of(MouseButton.SECONDARY, press));
    }

    private static String save(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private static GameState restore(String text) {
        return GameSerialization.createRegistry().bind(SerializationParser.parse(text)).get("GameState").asObject(GameState.class);
    }

    private record Request(GameLoop gameLoop, GameState candidate) implements Executable {
        @Override
        public void execute() {
            gameLoop.requestStateReplacement(candidate);
        }
    }

    private static final class Desktop {
        private final GameStateProvider states;
        private final UIRegistry ui = new UIRegistry();
        private final RenderableRegistry visuals = new RenderableRegistry();
        private final KeyboardState keyboard = new KeyboardState();
        private final GameLoop loop;
        private final Frame frame;

        private Desktop(GameState initial) {
            states = new GameStateProvider(initial);
            loop = new GameLoop(states, 1, visuals, ui, new PlayerControls(), SUBSTEPS);
            new InspectionPanel(ui, loop.getInspection());
            frame = new Frame(visuals, ui, loop.getCamera());
        }

        private void step(MouseInput mouse) {
            loop.step(DT, keyboard, mouse);
        }

        private int visualCount() {
            int count = 0;
            for (Renderable renderable : visuals) count++;
            return count;
        }

        private void paint() {
            Graphics2D graphics = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB).createGraphics();
            try {
                frame.getFrame().drawOverlay(graphics, 800, 600);
            } finally {
                graphics.dispose();
            }
        }
    }

    private static final class PointerProbe implements InteractiveUIComponent {
        private int moves;

        @Override public boolean hitWorld(double x, double y) { return true; }
        @Override public void mouseMoved(MousePosition position) { moves++; }
    }
}
