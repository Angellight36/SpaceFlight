package com.angellight.spacegame.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.CollisionMaterial;
import com.angellight.spacegame.physics.CollisionSolver;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class ContactOverlayTest {
    @Test
    void drawsBothCutsAndTheUncompressedCircleAtLargeWorldCoordinates() {
        BufferedImage origin = paint(0, true);
        BufferedImage distant = paint(0x1.0p40, true);
        assertArrayEquals(origin.getRGB(0, 0, 160, 120, null, 0, 160), distant.getRGB(0, 0, 160, 120, null, 0, 160));

        Color effective = new Color(origin.getRGB(80, 65));
        Color leftCut = new Color(origin.getRGB(42, 65));
        Color rightCut = new Color(origin.getRGB(118, 65));
        assertEquals(leftCut, rightCut);
        assertTrue(leftCut.getRed() > leftCut.getBlue());
        assertTrue(effective.getBlue() > leftCut.getBlue());
        assertEquals(Color.BLACK.getRGB(), origin.getRGB(35, 65));
        assertEquals(Color.BLACK.getRGB(), paint(0, false).getRGB(80, 65));
    }

    private static BufferedImage paint(double center, boolean visible) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        addBody(state, center, -center);
        addBody(state, center - 1.75, -center);
        addBody(state, center + 1.75, -center);
        CollisionSolver collisions = new CollisionSolver(state.physics);
        collisions.beginUpdate(true);
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.publish(state, Map.of(), new SnapshotContext(1, 0, 1, "empty-space"), collisions.captureDiagnostics());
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
        collider.setMaterial(new CollisionMaterial(100, 0, 0.25, false, 1));
        body.setCollider(collider);
        body.setPosition(x, y);
        state.physics.bodies.add(body);
    }
}
