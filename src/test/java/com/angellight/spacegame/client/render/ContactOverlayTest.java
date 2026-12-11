package com.angellight.spacegame.client.render;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class ContactOverlayTest {
    @Test
    void drawsRigidContactPointsAndColliderAtLargeWorldCoordinates() {
        BufferedImage origin = paint(0, true);
        BufferedImage distant = paint(0x1.0p40, true);
        assertArrayEquals(origin.getRGB(0, 0, 160, 120, null, 0, 160), distant.getRGB(0, 0, 160, 120, null, 0, 160));
        assertNotEquals(Color.BLACK.getRGB(), origin.getRGB(80, 60));
        assertNotEquals(Color.BLACK.getRGB(), origin.getRGB(40, 60));
        assertEquals(Color.BLACK.getRGB(), paint(0, false).getRGB(80, 60));
    }

    private static BufferedImage paint(double center, boolean visible) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        addBody(state, center, -center);
        addBody(state, center - 2, -center);
        addBody(state, center + 2, -center);
        GameSimulation simulation = new GameSimulation(state);
        simulation.enableCollisionDiagnostics();
        simulation.step(0.001, Map.of());
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.publish(state, Map.of(), new SnapshotContext(1, 0, 1, "empty-space"), simulation.collisionDiagnostics());
        ContactOverlay overlay = new ContactOverlay(snapshots.snapshots().iterator()::next);
        if (visible) {
            overlay.toggle();
        }

        BufferedImage image = new BufferedImage(160, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, 160, 120);
            graphics.translate(80, 60);
            graphics.scale(40, -40);
            overlay.drawWorldAnnotations(graphics, center, -center, new WorldScale(40));
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static void addBody(GameState state, double x, double y) {
        PhysicalBody body = new PhysicalBody(state.identification, 1);
        CircleCollider collider = new CircleCollider(1);
        collider.setRestitution(1);
        body.setCollider(collider);
        body.setPosition(x, y);
        state.physics.bodies.add(body);
    }
}
