package com.angellight.spacegame;

import com.angellight.spacegame.client.ui.UIRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;

/** Exercises startup selection and actual screen gestures through the shared GameLoop in every environment. */
class SimulationEnvironmentTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void startupContentsAndPlayerStateMatchEachEnvironment() {
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            Scene scene = new Scene(environment);
            int expectedBodies = environment == SimulationEnvironment.SOLAR_SYSTEM ? 4 : environment == SimulationEnvironment.SINGLE_PLANET ? 2 : environment == SimulationEnvironment.COMBAT_TEST ? 4 : 1;
            assertEquals(expectedBodies, scene.physics.bodies.size());
            int visualCount = 0;
            for (@SuppressWarnings("unused") var visual : scene.visuals) visualCount++;
            assertEquals(expectedBodies, visualCount);
            if (environment == SimulationEnvironment.EMPTY_SPACE) {
                assertEquals(0, scene.ship.getAngularVelocity());
                assertEquals(0, scene.ship.getHeadingRef().getTheta());
                assertVector(scene.ship.getPosition(), 0, 0, 0);
                assertVector(scene.ship.getVelocity(), 0, 0, 0);
            } else if (environment == SimulationEnvironment.COMBAT_TEST) {
                assertVector(scene.ship.getPosition(), 0, 0, 0);
                assertVector(scene.ship.getVelocity(), 0, 0, 0);
                assertEquals(0, scene.ship.getAngularVelocity());
                assertEquals(4, countSpacecraft(scene));
            } else {
                PhysicalBody planet = scene.planet();
                assertEquals(UniverseGenerator.STARTER_PLANET_MASS, planet.getMass());
                assertEquals(UniverseGenerator.STARTER_PLANET_RADIUS, planet.getCollider().getRadius());
                Vec2 offset = new Vec2(scene.ship.getPosition().x - planet.getPosition().x, scene.ship.getPosition().y - planet.getPosition().y);
                double separation = Math.hypot(offset.x, offset.y);
                assertEquals(planet.getCollider().getRadius() + scene.ship.getCollider().getGeometry().support(-1, 0), separation, 1e-8);
                assertEquals(Math.atan2(offset.y, offset.x), scene.ship.getHeading().getTheta(), 1e-12);
                assertEquals(planet.getAngularVelocity(), scene.ship.getAngularVelocity(), 1e-12);
                Vec2 surfaceVelocity = new Vec2(planet.getVelocity().x - planet.getAngularVelocity() * offset.y, planet.getVelocity().y + planet.getAngularVelocity() * offset.x);
                assertVector(scene.ship.getVelocity(), surfaceVelocity.x, surfaceVelocity.y, 1e-9);
                if (environment == SimulationEnvironment.SINGLE_PLANET) {
                    assertVector(planet.getPosition(), 0, 0, 0);
                    assertVector(planet.getVelocity(), 0, 0, 0);
                } else {
                    assertVector(planet.getPosition(), 1e8, 0, 0);
                    assertTrue(planet.getVelocity().y > 0);
                }
            }
        }
    }

    @Test
    void generationAndLaunchSelectionKeepTheSolarSystemAsDefault() {
        assertEquals(SimulationEnvironment.SOLAR_SYSTEM, SimulationEnvironment.fromArguments(new String[0]));
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            assertEquals(environment, SimulationEnvironment.fromArguments(new String[] {"--environment=" + environment.getArgument()}));
            Universe universe = new Universe(TEST_IDS);
            UniverseGenerator.generate(TEST_IDS, universe, new PhysicsRegistry(TEST_IDS), new RenderableRegistry(), environment);
            assertEquals(environment == SimulationEnvironment.EMPTY_SPACE || environment == SimulationEnvironment.COMBAT_TEST ? 0 : 1, universe.starSystems.size());
            if (environment == SimulationEnvironment.SOLAR_SYSTEM || environment == SimulationEnvironment.SINGLE_PLANET) {
                int bodyCount = 0;
                for (@SuppressWarnings("unused") var body : universe.starSystems.get(0).bodies) bodyCount++;
                assertEquals(environment == SimulationEnvironment.SOLAR_SYSTEM ? 3 : 1, bodyCount);
            }
        }
    }

    @Test
    void singlePlanetSupportsContactAndMovesNaturallyThenAllowsLiftoff() {
        Scene scene = new Scene(SimulationEnvironment.SINGLE_PLANET);
        PhysicalBody planet = scene.planet();
        scene.advance(120, noMouse());
        double radius = planet.getCollider().getRadius() + scene.ship.getCollider().getGeometry().support(-1, 0);
        assertEquals(radius, separation(scene.ship, planet), 1e-4);
        Vec2 offset = new Vec2(scene.ship.getPosition().x - planet.getPosition().x, scene.ship.getPosition().y - planet.getPosition().y);
        Vec2 surfaceVelocity = new Vec2(planet.getVelocity().x - planet.getAngularVelocity() * offset.y, planet.getVelocity().y + planet.getAngularVelocity() * offset.x);
        assertVector(scene.ship.getVelocity(), surfaceVelocity.x, surfaceVelocity.y, 0.02);
        scene.step(mouse(scene.ship.getPosition().x, scene.ship.getPosition().y, 300, 300, MouseButton.PRIMARY));
        scene.advance(120, outwardMouse(scene.ship, pixelsForForce(0.5)));
        assertTrue(separation(scene.ship, planet) > radius + 0.3);
        Vec2 radial = new Vec2(scene.ship.getPosition().x - planet.getPosition().x, scene.ship.getPosition().y - planet.getPosition().y);
        Vec2 relativeVelocity = new Vec2(scene.ship.getVelocity().x - planet.getVelocity().x, scene.ship.getVelocity().y - planet.getVelocity().y);
        double radialSpeed = (radial.x * relativeVelocity.x + radial.y * relativeVelocity.y) / Math.hypot(radial.x, radial.y);
        assertTrue(radialSpeed > 0.3);
        assertTrue(Math.hypot(planet.getVelocity().x, planet.getVelocity().y) > 0, "Once contact ends, the planet must respond to the ship's gravity rather than being immobilized");
    }

    @Test
    void emptySpaceCenteredBurnAcceleratesAndReleasePreservesMomentum() {
        Scene scene = new Scene(SimulationEnvironment.EMPTY_SPACE);
        scene.step(mouse(0, 0, 300, 300, MouseButton.PRIMARY));
        scene.advance(60, mouse(999, 999, 300 + pixelsForForce(0.5), 300, MouseButton.PRIMARY));
        assertVector(scene.ship.getVelocity(), 0.5, 0, 1e-10);
        assertTrue(scene.ship.getPosition().x > 0.24 && scene.ship.getPosition().x < 0.26);
        assertEquals(0, scene.ship.getAngularVelocity());
        Vec2 before = scene.ship.getPosition();
        scene.advance(60, noMouse());
        assertVector(scene.ship.getVelocity(), 0.5, 0, 1e-10);
        assertEquals(0.5, scene.ship.getPosition().x - before.x, 1e-10);
        assertVector(scene.loop.getPlayerForce(), 0, 0, 0);
        assertVector(scene.ship.getAcceleration(), 0, 0, 0);
    }

    @Test
    void differentialBurnTurnsAndReleasePreservesAngularMomentum() {
        Scene scene = new Scene(SimulationEnvironment.EMPTY_SPACE);
        scene.step(mouse(1, 0, 300, 300, MouseButton.SECONDARY));
        scene.advance(3, mouse(999, 999, 400, 200, MouseButton.SECONDARY));
        double omega = scene.ship.getAngularVelocity();
        assertTrue(omega > 0);
        assertTrue(scene.ship.getVelocity().x > 0);
        double heading = scene.ship.getHeadingRef().getTheta();
        double momentum = scene.ship.getMomentOfInertia() * omega;
        scene.advance(60, noMouse());
        assertEquals(omega, scene.ship.getAngularVelocity(), 1e-12);
        assertEquals(momentum, scene.ship.getMomentOfInertia() * scene.ship.getAngularVelocity(), 1e-12);
        assertEquals(heading + omega, scene.ship.getHeadingRef().getTheta(), 1e-9);
        assertEquals(0, scene.ship.getAngularAcceleration());
        assertVector(scene.loop.getPlayerThrust(), 0, 0, 0);
    }

    private static final class Scene {
        private final PhysicsRegistry physics = new PhysicsRegistry(new IDGenerator());
        private final RenderableRegistry visuals = new RenderableRegistry();
        private final GameLoop loop;
        private final PhysicalBody ship;
        private final KeyboardState keyboard = new KeyboardState();
        private Scene(SimulationEnvironment environment) {
            loop = new GameLoop(new GameStateProvider(com.angellight.spacegame.TestWorlds.create(physics.getIdentification(), physics, environment)), 1, visuals, new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
            ship = loop.getPlayer().physicalBody;
        }
        private PhysicalBody planet() {
            for (PhysicalBody body : physics.bodies) if (body != ship && body.getMass() == UniverseGenerator.STARTER_PLANET_MASS) {
                return body;
            }
            throw new AssertionError("Missing starter planet");
        }
        private void step(MouseInput mouse) {
            loop.step(1d / 60, keyboard, mouse);
        }
        private void advance(int steps, MouseInput mouse) {
            for (int i = 0; i < steps; i++) step(mouse);
        }
    }
    private static double separation(PhysicalBody a, PhysicalBody b) {
        return Math.hypot(a.getPosition().x - b.getPosition().x, a.getPosition().y - b.getPosition().y);
    }

    private static int countSpacecraft(Scene scene) {
        int count = 0;
        for (@SuppressWarnings("unused") var ship : scene.loop.getState().spacecraft) count++;
        return count;
    }
    private static MouseInput mouse(double x, double y, double screenX, double screenY, MouseButton... buttons) {
        return new MouseInput(true, x, y, screenX, screenY, Set.of(buttons));
    }
    private static MouseInput noMouse() {
        return new MouseInput(false, 0, 0, Set.of());
    }
    private static double pixelsForForce(double newtons) {
        return PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS * newtons / PlayerControls.MAX_THRUST_NEWTONS;
    }
    private static MouseInput outwardMouse(PhysicalBody ship, double distance) {
        double heading = ship.getHeading().getTheta();
        return mouse(0, 0, 300 + distance * Math.cos(heading), 300 - distance * Math.sin(heading), MouseButton.PRIMARY);
    }
    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }
}
