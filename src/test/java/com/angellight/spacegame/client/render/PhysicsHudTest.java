package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class PhysicsHudTest {
    @Test
    void drawsCelestialObservationWithoutAdvancingTheAuthoritativeWorld() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        CelestialBody planet = null;
        for (var system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    planet = body;
                    break;
                }
            }
            if (planet != null) {
                break;
            }
        }
        if (planet == null) {
            throw new AssertionError("Missing starter planet");
        }
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(state, new SnapshotContext(1, 0, 1, SimulationEnvironment.SOLAR_SYSTEM.getArgument()));
        EntitySnapshot observed = generator.snapshotOf(planet.physicalBody).orElseThrow();
        double x = planet.physicalBody.getPosition().x;
        double y = planet.physicalBody.getPosition().y;
        PhysicsHud hud = new PhysicsHud(new FixedObservation(observed));
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            hud.drawScreen(graphics, image.getWidth(), image.getHeight());
            hud.drawScreen(graphics, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }

        assertNotEquals(Color.BLACK.getRGB(), image.getRGB(500, 260));
        assertEquals(0, state.getSimulationSeconds());
        assertEquals(x, planet.physicalBody.getPosition().x);
        assertEquals(y, planet.physicalBody.getPosition().y);
    }

    private static final class FixedObservation implements Supplier<EntitySnapshot> {
        private final EntitySnapshot snapshot;
        private FixedObservation(EntitySnapshot snapshot) { this.snapshot = snapshot; }
        @Override public EntitySnapshot get() { return snapshot; }
    }
}
