package com.angellight.spacegame;

import com.angellight.spacegame.ui.UIRegistry;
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
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;

/** Exercises startup selection and actual screen gestures through the shared GameLoop in all three environments. */
class SimulationEnvironmentTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void startupContentsAndPlayerStateMatchEachEnvironment() {
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            Scene scene = new Scene(environment);
            int expectedBodies = environment == SimulationEnvironment.SOLAR_SYSTEM ? 4 : environment == SimulationEnvironment.SINGLE_PLANET ? 2 : 1;
            assertEquals(expectedBodies, scene.physics.bodies.size());
            int visualCount = 0;
            for (@SuppressWarnings("unused") var visual : scene.visuals) visualCount++;
            assertEquals(expectedBodies, visualCount);
            assertEquals(0, scene.ship.getAngularVelocity());
            assertEquals(0, scene.ship.getHeadingRef().getTheta());
            if (environment == SimulationEnvironment.EMPTY_SPACE) {
                assertVector(scene.ship.getPosition(), 0, 0, 0);
                assertVector(scene.ship.getVelocity(), 0, 0, 0);
            } else {
                PhysicalBody planet = scene.planet();
                assertEquals(UniverseGenerator.STARTER_PLANET_MASS, planet.getMass());
                assertEquals(UniverseGenerator.STARTER_PLANET_RADIUS, planet.getCollider().getRadius());
                assertEquals(planet.getCollider().getRadius() + scene.ship.getCollider().getRadius(), scene.ship.getPosition().x - planet.getPosition().x, 1e-8);
                assertVector(scene.ship.getVelocity(), planet.getVelocity().x, planet.getVelocity().y, 0);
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
            assertEquals(environment == SimulationEnvironment.EMPTY_SPACE ? 0 : 1, universe.starSystems.size());
            if (environment != SimulationEnvironment.EMPTY_SPACE) {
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
        double radius = planet.getCollider().getRadius() + scene.ship.getCollider().getRadius();
        assertEquals(radius, separation(scene.ship, planet), 1e-6);
        assertVector(scene.ship.getVelocity(), planet.getVelocity().x, planet.getVelocity().y, 1e-8);
        scene.step(mouse(scene.ship.getPosition().x, 0, 300, 300, MouseButton.PRIMARY));
        scene.advance(120, mouse(0, 0, 300 + pixelsForForce(0.5), 300, MouseButton.PRIMARY));
        assertTrue(separation(scene.ship, planet) > radius + 0.3);
        assertTrue(scene.ship.getVelocity().x - planet.getVelocity().x > 0.3);
        assertTrue(planet.getVelocity().x > 0, "Once contact ends, the planet must respond to the ship's gravity rather than being immobilized");
        assertEquals(0, scene.ship.getAngularVelocity());
    }

    @Test
    void singlePlanetStaticFrictionHoldsSmallThrustAndLargerTangentialThrustSlides() {
        Scene scene = new Scene(SimulationEnvironment.SINGLE_PLANET);
        scene.step(mouse(0, 0, 300, 300, MouseButton.PRIMARY));
        scene.advance(120, mouse(0, 0, 300, 300 - pixelsForForce(0.1), MouseButton.PRIMARY));
        assertEquals(0, scene.ship.getPosition().y - scene.planet().getPosition().y, 1e-6);
        scene.advance(120, mouse(0, 0, 300, 300 - pixelsForForce(0.5), MouseButton.PRIMARY));
        assertTrue(scene.ship.getPosition().y - scene.planet().getPosition().y > 0.1);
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
    void emptySpaceOffCenterBurnRotatesItsAttachmentAndReleasePreservesAngularMomentum() {
        Scene scene = new Scene(SimulationEnvironment.EMPTY_SPACE);
        scene.step(mouse(1, 0, 364, 300, MouseButton.SECONDARY));
        scene.advance(120, mouse(999, 999, 364, 300 - pixelsForForce(0.5), MouseButton.SECONDARY));
        assertVector(scene.ship.getVelocity(), 0, 1, 1e-9);
        double omega = scene.ship.getAngularVelocity();
        assertTrue(omega > 0.8 && omega < 0.99, "Torque should decrease as the attachment rotates toward the upward force");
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
            loop = new GameLoop(new GameStateProvider(GameInitializer.create(physics.getIdentification(), physics, environment)), 1, visuals, new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
            ship = loop.getPlayer().physicalBody;
        }
        private PhysicalBody planet() {
            for (PhysicalBody body : physics.bodies) if (body != ship && body.getMass() == UniverseGenerator.STARTER_PLANET_MASS) return body;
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
    private static MouseInput mouse(double x, double y, double screenX, double screenY, MouseButton... buttons) {
        return new MouseInput(true, x, y, screenX, screenY, Set.of(buttons));
    }
    private static MouseInput noMouse() {
        return new MouseInput(false, 0, 0, Set.of());
    }
    private static double pixelsForForce(double newtons) {
        return PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS * newtons / PlayerControls.MAX_THRUST_NEWTONS;
    }
    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }
}
