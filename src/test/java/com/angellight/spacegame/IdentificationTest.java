package com.angellight.spacegame;

import com.angellight.spacegame.client.ui.UIRegistry;
import static org.junit.jupiter.api.Assertions.*;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.Registry;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.OrbitalSystem;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.ReferenceFrame;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

class IdentificationTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void independentWorldsReuseIdsWithoutSharingAnAllocator() {
        GameState first = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        GameState second = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        assertNotSame(first.identification, second.identification);
        assertEquals(0, first.getID());
        assertEquals(first.getID(), second.getID());
        assertEquals(first.identification.getCurrentCount(), second.identification.getCurrentCount());
        Set<Long> issued = new HashSet<>();
        for (Identification object : census(first)) assertTrue(issued.add(object.getID()));
        assertEquals(census(first).size(), issued.size());
        long otherCount = second.identification.getCurrentCount();
        new PhysicalBody(first.identification, 1);
        assertEquals(otherCount, second.identification.getCurrentCount());
        assertEquals(otherCount, new PhysicalBody(second.identification, 1).getID());
        assertEquals(1, first.getPlayer(1).id());
    }

    @Test
    void constructorsAllocateOnceWhileSharedReferencesAndRegistrationKeepExistingIds() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        Universe universe = new Universe(TEST_IDS);
        long before = TEST_IDS.getCurrentCount();
        PhysicalBody supplied = new PhysicalBody(TEST_IDS, 5);
        CelestialBody first = new CelestialBody(TEST_IDS, CelestialBody.Kind.PLANET, supplied, 2);
        CelestialBody second = new CelestialBody(TEST_IDS, CelestialBody.Kind.MOON, 3, 1);
        assertEquals(before + 4, TEST_IDS.getCurrentCount());
        StarSystem system = new StarSystem(physics.getIdentification(), physics);
        StarSystem other = new StarSystem(physics.getIdentification(), physics, new RenderableRegistry());
        universe.starSystems.add(system);
        universe.starSystems.add(other);
        assertEquals(before + 6, TEST_IDS.getCurrentCount());
        SpaceShip ship = new SpaceShip(physics.getIdentification(), physics);
        SpaceShip legacyShip = new SpaceShip(physics.getIdentification(), physics, new RenderableRegistry());
        assertEquals(before + 10, TEST_IDS.getCurrentCount());
        GameState state = new GameState(physics.getIdentification(), universe, physics, SimulationEnvironment.EMPTY_SPACE, 12.5);
        assertEquals(before + 11, TEST_IDS.getCurrentCount());
        system.spawn(first);
        other.spawn(second);
        GameState.Player player = state.addPlayer(42, ship);
        state.registerSpacecraft(legacyShip);
        assertEquals(before + 12, TEST_IDS.getCurrentCount());
        Map<Identification, Long> original = remember(census(state));
        long registered = TEST_IDS.getCurrentCount();
        for (int repeat = 0; repeat < 10; repeat++) {
            assertSame(first, system.spawn(first));
            assertSame(ship, state.registerSpacecraft(ship));
            assertSame(player, state.addPlayer(42, ship));
            assertSame(physics, system.getPhysicsRegistry());
            assertSame(physics, ship.getPhysicsRegistry());
            assertSame(supplied, first.physicalBody);
            assertSame(supplied, physics.bodies.get(0));
            assertSame(ship, player.spacecraft());
            ship.physicalBody.setMass(2 + repeat);
            ship.physicalBody.setPosition(repeat, -repeat);
            ship.physicalBody.setCollider(new CircleCollider(1 + repeat));
            ship.physicalBody.setHeading(new Angle2D(0.1 * repeat));
            assertIds(original);
        }
        assertNotEquals(first.getID(), supplied.getID());
        assertNotEquals(ship.getID(), ship.physicalBody.getID());
        assertEquals(42, player.id());
        assertEquals(registered, TEST_IDS.getCurrentCount());
    }

    @Test
    void simulationSnapshotsInspectionRenderingAndPreviewBuffersDoNotIssueIds() throws Exception {
        for (SimulationEnvironment environment : SimulationEnvironment.values()) SwingUtilities.invokeAndWait(new UpdateCase(environment));
    }

    @Test
    void ownedConfigurationAndTemporaryMathFactoriesAndViewsStayOutsideIdentification() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        StarSystem system = new StarSystem(physics.getIdentification(), physics);
        PhysicalBody first = new PhysicalBody(TEST_IDS, 2);
        PhysicalBody second = new PhysicalBody(TEST_IDS, 4);
        first.setPosition(10, 20);
        second.setPosition(30, 40);
        long before = TEST_IDS.getCurrentCount();
        for (int repeat = 0; repeat < 30; repeat++) {
            OrbitalSystem grouping = new OrbitalSystem(first, second);
            ReferenceFrame frame = new ReferenceFrame(first);
            CircleCollider collider = new CircleCollider(2);
            Object[] excluded = {grouping, frame, frame.capture(), collider, new Vec2(1, 2), new Angle2D(0.2), new SpaceShipIntent(0.2, 0.5), new EntityIdentity(7, "display"), new Registry<>(), BodyFactory.forSystem(system.getIdentification(), system).planet(), new SerializationBuffer()};
            for (Object object : excluded) assertFalse(object instanceof Identification, object.getClass().getName());
            grouping.getPosition();
            grouping.getVelocity();
            frame.getPos(second);
            VectorMath.sum(first.getPosition(), second.getPosition());
            first.getHeading();
        }
        assertEquals(before, TEST_IDS.getCurrentCount());
    }

    @Test
    void concurrentConstructionUsesTheSameInstanceSequence() throws Exception {
        int workers = 6;
        int perWorker = 200;
        ExecutorService executor = Executors.newFixedThreadPool(workers);
        long before = TEST_IDS.getCurrentCount();
        try {
            List<Callable<List<Identification>>> jobs = new ArrayList<>();
            for (int worker = 0; worker < workers; worker++) jobs.add(new CreationTask(worker, perWorker));
            Set<Long> ids = new HashSet<>();
            for (Future<List<Identification>> future : executor.invokeAll(jobs)) {
                for (Identification object : future.get()) assertTrue(ids.add(object.getID()));
            }
            assertEquals(workers * perWorker, ids.size());
            assertEquals(before + workers * perWorker, TEST_IDS.getCurrentCount());
        } finally {
            executor.shutdownNow();
        }
    }

    private static List<Identification> census(GameState state) {
        List<Identification> result = new ArrayList<>();
        result.add(state);
        result.add(state.universe);
        result.add(state.physics);
        for (StarSystem system : state.universe.starSystems) {
            result.add(system);
            for (CelestialBody body : system.bodies) result.add(body);
        }
        for (SpaceShip ship : state.spacecraft) result.add(ship);
        for (GameState.Player player : state.players) result.add(player);
        for (PhysicalBody body : state.physics.bodies) result.add(body);
        return result;
    }

    private static Map<Identification, Long> remember(List<Identification> objects) {
        Map<Identification, Long> result = new IdentityHashMap<>();
        for (Identification object : objects) result.put(object, object.getID());
        return result;
    }

    private static void assertIds(Map<Identification, Long> expected) {
        for (var entry : expected.entrySet()) assertEquals(entry.getValue().longValue(), entry.getKey().getID());
    }

    private record CreationTask(int kind, int count) implements Callable<List<Identification>> {
        @Override public List<Identification> call() {
            List<Identification> result = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                if (kind % 3 == 0) {
                    result.add(new PhysicalBody(TEST_IDS, 1));
                }
                else if (kind % 3 == 1) {
                    result.add(new Universe(TEST_IDS));
                }
                else {
                    result.add(new PhysicsRegistry(TEST_IDS));
                }
            }
            return result;
        }
    }

    private static final class Controls implements SpaceShipControls {
        private int frame;
        @Override public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) {
            frame++;
            return frame % 3 == 0 ? SpaceShipIntent.NONE : new SpaceShipIntent(0.04, 0.5);
        }
        @Override public float collectTimeAcceleration(KeyboardState keyboard) { return frame % 4 == 0 ? 0 : 1; }
    }

    private record UpdateCase(SimulationEnvironment environment) implements Runnable {
        @Override public void run() {
            GameState state = GameInitializer.create(environment);
            Map<Identification, Long> original = remember(census(state));
            long before = state.identification.getCurrentCount();
            GameSimulation simulation = new GameSimulation(state);
            for (int step = 0; step < 10; step++) simulation.step(0.001, Map.of());
            RenderableRegistry visuals = new RenderableRegistry();
            UIRegistry ui = new UIRegistry();
            GameLoop loop = new GameLoop(new GameStateProvider(state), state.getFirstPlayer().id(), visuals, ui, new Controls(), GameLoop.PHYSICS_SUBSTEPS);
            EntityInspection inspection = loop.getInspection();
            inspection.setDetailedForcesEnabled(true);
            Camera camera = new Camera(visuals, new WorldScale(environment.getInitialPixelsPerWorldUnit()));
            Frame frames = new Frame(visuals, ui, camera);
            WorldView view = new WorldView(frames);
            view.setSize(900, 700);
            BufferedImage image = new BufferedImage(900, 700, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                KeyboardState keyboard = new KeyboardState();
                MouseInput mouse = new MouseInput(false, 0, 0, Set.of());
                for (int step = 0; step < 24; step++) {
                    loop.step(1d / 240, keyboard, mouse);
                    inspection.relativeToUniverse();
                    inspection.getForceBreakdown();
                    inspection.relativeToNearest();
                    inspection.getForceBreakdown();
                    state.getCodec().serialize(state).toString();
                    view.paint(graphics);
                    assertIds(original);
                    assertEquals(before, state.identification.getCurrentCount());
                }
            } finally {
                graphics.dispose();
            }
        }
    }
}
