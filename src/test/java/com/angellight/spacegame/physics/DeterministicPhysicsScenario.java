package com.angellight.spacegame.physics;

import java.util.Map;
import java.util.Random;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Fixed-step surface scenario shared by contact regression tests and the retained diagnostic runner. */
final class DeterministicPhysicsScenario {
    static final int BASELINE_TICKS_PER_SECOND = 240;
    static final int BASELINE_SUBDIVISIONS = 10;

    private final Configuration configuration;
    private final GameState state;
    private final GameSimulation simulation;
    private final PhysicalBody planet;
    private final SpaceShip ship;

    private DeterministicPhysicsScenario(Configuration configuration) {
        this.configuration = configuration;
        state = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET, new Random(configuration.seed()));
        planet = state.physics.bodies.get(0);
        ship = state.getFirstPlayer().spacecraft();
        planet.setAngularVelocity(configuration.planetAngularVelocity());
        if (!configuration.planetaryFriction()) {
            planet.getCollider().setFriction(0, 0);
        }
        placeShipOnSurface();
        simulation = new GameSimulation(state);
    }

    static DeterministicPhysicsScenario create(Configuration configuration) {
        return new DeterministicPhysicsScenario(configuration);
    }

    private void placeShipOnSurface() {
        PhysicalBody body = ship.physicalBody;
        body.setReferenceFrame(planet.getCoordinateFrame());
        double surfaceAngle = configuration.surfaceAngleRadians();
        double heading = surfaceAngle + configuration.orientationOffsetRadians();
        double radialX = Math.cos(surfaceAngle);
        double radialY = Math.sin(surfaceAngle);
        double localOutwardX = Math.cos(surfaceAngle - heading);
        double localOutwardY = Math.sin(surfaceAngle - heading);
        double support = body.getCollider().getGeometry().support(-localOutwardX, -localOutwardY);
        var centerOfMass = body.getCenterOfMass();
        double centerOffset = centerOfMass.x() * localOutwardX + centerOfMass.y() * localOutwardY;
        double distance = planet.getCollider().getRadius() + support + centerOffset + configuration.surfaceClearanceMeters();
        Vec2 planetPosition = planet.getPosition();
        double offsetX = distance * radialX;
        double offsetY = distance * radialY;
        body.setPosition(planetPosition.x + offsetX, planetPosition.y + offsetY);
        body.setHeading(new Angle2D(heading));

        Vec2 planetVelocity = planet.getVelocity();
        double surfaceVelocityX = planetVelocity.x - configuration.planetAngularVelocity() * offsetY;
        double surfaceVelocityY = planetVelocity.y + configuration.planetAngularVelocity() * offsetX;
        double tangentX = -radialY;
        double tangentY = radialX;
        body.setVelocity(surfaceVelocityX + configuration.radialVelocity() * radialX + configuration.tangentialVelocity() * tangentX, surfaceVelocityY + configuration.radialVelocity() * radialY + configuration.tangentialVelocity() * tangentY);
        body.setAngularVelocity(configuration.planetAngularVelocity() + configuration.relativeAngularVelocity());
        if (!configuration.parentedFrame()) {
            body.setReferenceFrame(ReferenceFrame.universe());
        }
    }

    void enableTrace(RigidContactTrace trace) {
        simulation.enableRigidContactTrace(trace);
    }

    void advanceTicks(int ticks, SpaceShipIntent intent) {
        Map<Long, SpaceShipIntent> input = intent.power() == 0 ? Map.of() : Map.of(1L, intent);
        for (int tick = 0; tick < ticks; tick++) {
            simulation.advance(1d / configuration.ticksPerSecond(), configuration.subdivisions(), input);
        }
    }

    void advanceTicks(int ticks) {
        advanceTicks(ticks, configuration.input());
    }

    Configuration configuration() { return configuration; }
    GameState state() { return state; }
    GameSimulation simulation() { return simulation; }
    PhysicalBody planet() { return planet; }
    SpaceShip ship() { return ship; }

    record Configuration(long seed, double surfaceAngleRadians, double surfaceClearanceMeters, double orientationOffsetRadians, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, double planetAngularVelocity, int ticksPerSecond, int subdivisions, SpaceShipIntent input, boolean parentedFrame, boolean planetaryFriction) {
        Configuration(long seed, double surfaceAngleRadians, double surfaceClearanceMeters, double orientationOffsetRadians, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, double planetAngularVelocity, int ticksPerSecond, int subdivisions, SpaceShipIntent input) {
            this(seed, surfaceAngleRadians, surfaceClearanceMeters, orientationOffsetRadians, radialVelocity, tangentialVelocity, relativeAngularVelocity, planetAngularVelocity, ticksPerSecond, subdivisions, input, true, true);
        }

        Configuration(long seed, double surfaceAngleRadians, double surfaceClearanceMeters, double orientationOffsetRadians, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, double planetAngularVelocity, int ticksPerSecond, int subdivisions, SpaceShipIntent input, boolean parentedFrame) {
            this(seed, surfaceAngleRadians, surfaceClearanceMeters, orientationOffsetRadians, radialVelocity, tangentialVelocity, relativeAngularVelocity, planetAngularVelocity, ticksPerSecond, subdivisions, input, parentedFrame, true);
        }

        Configuration {
            if (!Double.isFinite(surfaceAngleRadians) || !Double.isFinite(surfaceClearanceMeters) || surfaceClearanceMeters < 0 || !Double.isFinite(orientationOffsetRadians) || !Double.isFinite(radialVelocity) || !Double.isFinite(tangentialVelocity) || !Double.isFinite(relativeAngularVelocity) || !Double.isFinite(planetAngularVelocity) || ticksPerSecond < 1 || subdivisions < 1) {
                throw new IllegalArgumentException("Deterministic scenario values must be finite with positive fixed-step settings");
            }
            java.util.Objects.requireNonNull(input, "input");
        }

        double tickSeconds() { return 1d / ticksPerSecond; }
    }
}
