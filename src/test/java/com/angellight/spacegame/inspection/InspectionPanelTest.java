package com.angellight.spacegame.inspection;

import com.angellight.spacegame.GameStateProvider;
import static org.junit.jupiter.api.Assertions.*;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

class InspectionPanelTest {
    @Test
    void selectorsChangeInspectionOnlyAndTrackNewBodies() {
        Scene scene = new Scene(SimulationEnvironment.SOLAR_SYSTEM);
        var followed = scene.loop.getCamera().getFollowTarget();
        scene.choose(45, scene.indexOf("PLANET"));
        scene.choose(90, scene.indexOf("STAR") + 2);
        assertTrue(scene.inspection.get().identity().name().startsWith("PLANET"));
        assertTrue(scene.inspection.get().inspectedOrbit().orElseThrow().reference().identity().name().startsWith("STAR"));
        assertSame(followed, scene.loop.getCamera().getFollowTarget());

        var state = scene.loop.getState();
        var body = new com.angellight.spacegame.physics.PhysicalBody(state.identification, 1);
        body.setPosition(1e12, 1e12);
        state.physics.bodies.add(body);
        scene.tick(300, 20, 0);
        scene.paint();
        scene.choose(45, scene.indexOf("BODY"));
        assertEquals(scene.loop.getEntitySnapshot(body).orElseThrow().identity(), scene.inspection.get().identity());
        scene.choose(90, 1);
        assertEquals(EntityInspection.ReferenceMode.UNIVERSE, scene.inspection.getReferenceMode());
        assertTrue(scene.inspection.get().inspectedOrbit().isEmpty());
    }

    @Test
    void recordingDefaultsToTheControlledSpacecraftAndIdentifiesItsTarget() {
        RecordingControl control = new RecordingControl();
        Scene scene = new Scene(SimulationEnvironment.SOLAR_SYSTEM, control);
        scene.click(60, 156);
        assertTrue(control.startRequested);
        assertTrue(control.followControlledSpacecraft);
        assertEquals("Recording target: follow SHIP #12", scene.panel.recordingTargetDescription());
    }

    @Test
    void detailsUseTheDiagnosticCacheAndFrequencyAndKeepMouseInputOutOfFlight() {
        Scene scene = new Scene(SimulationEnvironment.SOLAR_SYSTEM);
        double scale = scene.loop.getCamera().getWorldScale().getPixelsPerWorldUnit();
        scene.choose(90, scene.indexOf("MOON") + 2);
        assertEquals(0, scene.inspection.getDiagnosticCalculationCount());
        scene.click(60, 126);
        assertTrue(scene.inspection.isDetailedForcesEnabled());
        assertTrue(ForceBreakdownText.format(scene.inspection.getForceBreakdown().orElseThrow()).contains("relative to MOON"));
        long count = scene.inspection.getDiagnosticCalculationCount();
        scene.paint();
        assertEquals(count, scene.inspection.getDiagnosticCalculationCount());
        scene.clock.now += 200_000_000;
        scene.tick(300, 250, 4);
        scene.paint();
        assertEquals(count + 1, scene.inspection.getDiagnosticCalculationCount());

        scene.tick(90, 185, -10);
        assertEquals(20, scene.inspection.getDiagnosticRefreshHz());
        scene.tick(140, 185, 0, MouseButton.PRIMARY);
        scene.tick(850, 200, 0, MouseButton.PRIMARY);
        assertEquals(0, scene.loop.getPlayerThrust().x);
        scene.tick(850, 200, 0);
        assertEquals(20.1, scene.inspection.getDiagnosticRefreshHz(), 1e-12);
        assertEquals(scale, scene.loop.getCamera().getWorldScale().getPixelsPerWorldUnit());
        scene.click(60, 126);
        assertFalse(scene.inspection.isDetailedForcesEnabled());
        assertTrue(scene.inspection.getForceBreakdown().isEmpty());

        scene.loop.getPlayer().physicalBody.getHeadingRef().setAngle(Math.PI);
        scene.tick(850, 200, -1, MouseButton.PRIMARY);
        scene.tick(60, 200, 0, MouseButton.PRIMARY);
        assertTrue(scene.loop.getPlayerThrust().x < 0);
        assertFalse(scene.inspection.isDetailedForcesEnabled());
        assertEquals(scale * 1.2, scene.loop.getCamera().getWorldScale().getPixelsPerWorldUnit(), 1e-12);
    }

    private static final class Scene {
        private final UIRegistry ui = new UIRegistry();
        private final Clock clock = new Clock();
        private final GameLoop loop;
        private final EntityInspection inspection;
        private final InspectionPanel panel;

        private Scene(SimulationEnvironment environment) {
            this(environment, null);
        }

        private Scene(SimulationEnvironment environment, DiagnosticRecordingControl recordingControl) {
            loop = new GameLoop(new GameStateProvider(GameInitializer.create(environment)), 1, new RenderableRegistry(), ui, new PlayerControls(), 10);
            var bodies = loop.getState().universe.starSystems.get(0).bodies.iterator();
            bodies.next();
            var planet = bodies.next();
            var planetPosition = planet.physicalBody.getPositionRef();
            var shipBody = loop.getPlayer().physicalBody;
            double rearSupport = shipBody.getCollider().getGeometry().support(-1, 0);
            shipBody.setPosition(planetPosition.x + planet.physicalBody.getCollider().getRadius() + rearSupport + 1e-4, planetPosition.y);
            shipBody.setVelocity(planet.physicalBody.getVelocityRef());
            shipBody.getHeadingRef().setAngle(0);
            inspection = new EntityInspection(loop::getEntitySnapshots, loop.getPlayerSnapshot().identity(), clock);
            panel = new InspectionPanel(ui, inspection, recordingControl);
            paint();
        }

        private void paint() {
            BufferedImage image = new BufferedImage(1000, 700, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                ui.prepareFrame();
                ui.drawScreen(graphics, image.getWidth(), image.getHeight());
            } finally {
                graphics.dispose();
            }
        }

        private void tick(int x, int y, int wheel, MouseButton... buttons) {
            loop.step(1d / 240, new KeyboardState(), new MouseInput(true, 0, 0, x, y, Set.of(buttons), wheel));
        }

        private void click(int x, int y) {
            tick(x, y, 0, MouseButton.PRIMARY);
            tick(x, y, 0);
            paint();
        }

        private void choose(int headerY, int index) {
            click(60, headerY);
            click(60, 106 + index * 22 + 11);
        }

        private int indexOf(String kind) {
            int index = 0;
            for (var entity : inspection.getEntities()) {
                if (entity.identity().name().startsWith(kind)) {
                    return index;
                }
                index++;
            }
            throw new AssertionError(kind);
        }
    }

    private static final class Clock implements LongSupplier {
        private long now;
        @Override public long getAsLong() { return now; }
    }

    private static final class RecordingControl implements DiagnosticRecordingControl {
        private boolean startRequested;
        private boolean followControlledSpacecraft;
        private boolean requestPending;

        @Override public void startRecording(long observedEntityId, boolean followControlledSpacecraft, int categoryMask) {
            startRequested = true;
            this.followControlledSpacecraft = followControlledSpacecraft;
            requestPending = true;
        }

        @Override public void stopRecording() { }
        @Override public boolean isRecording() { return false; }
        @Override public boolean isRecordingRequestPending() { return requestPending; }
        @Override public String recordingStatus() { return "Ready"; }
        @Override public String controlledSpacecraftDescription() { return "SHIP #12"; }
    }
}
