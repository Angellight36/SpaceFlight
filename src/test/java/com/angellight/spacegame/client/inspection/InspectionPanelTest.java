package com.angellight.spacegame.client.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.InspectionSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

class InspectionPanelTest {
    @Test
    void inspectionTracksCelestialPublicationAndDrawsWithoutSimulationOwnership() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        StarSystem system = state.universe.starSystems.iterator().next();
        CelestialBody star = bodyOfKind(system, CelestialBody.Kind.STAR);
        CelestialBody planet = bodyOfKind(system, CelestialBody.Kind.PLANET);
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(state, context(1));
        SnapshotSource source = new SnapshotSource(generator.snapshots());
        EntitySnapshot planetSnapshot = generator.snapshotOf(planet.physicalBody).orElseThrow();
        EntityInspection inspection = new EntityInspection(source, planetSnapshot.identity());
        UIRegistry ui = new UIRegistry();
        new InspectionPanel(ui, inspection);

        inspection.observe(planet.getID());
        assertEquals(planet.getID(), inspection.get().identity().id());
        inspection.relativeTo(star.getID());
        InspectionSnapshot relative = inspection.get().component(InspectionSnapshot.class).orElseThrow();
        assertEquals(star.getID(), relative.reference().orElseThrow().identity().id());
        assertTrue(inspection.get().inspectedOrbit().isPresent());
        inspection.relativeToUniverse();
        assertTrue(inspection.get().component(InspectionSnapshot.class).orElseThrow().reference().isEmpty());

        CelestialBody asteroid = BodyFactory.forSystem(system.getIdentification(), system).asteroid().mass(1e10).radius(5).position(1e8, 0).spawn();
        generator.publish(state, context(2));
        source.replace(generator.snapshots());
        inspection.refresh();
        assertEquals(state.physics.bodies.size(), inspection.getEntities().size());
        inspection.observe(asteroid.getID());
        assertEquals(asteroid.getID(), inspection.get().identity().id());
        assertNotNull(inspection.getNavigationReadout());

        BufferedImage image = new BufferedImage(1000, 700, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            ui.prepareFrame();
            ui.drawScreen(graphics, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }
        assertTrue(inspection.getEntities().size() >= 2);
    }

    private static SnapshotContext context(long update) {
        return new SnapshotContext(update, update * 0.1, 1, SimulationEnvironment.SOLAR_SYSTEM.getArgument());
    }

    private static CelestialBody bodyOfKind(StarSystem system, CelestialBody.Kind kind) {
        for (CelestialBody body : system.bodies) {
            if (body.getKind() == kind) {
                return body;
            }
        }
        throw new AssertionError("Missing celestial kind " + kind);
    }

    private static final class SnapshotSource implements Supplier<List<EntitySnapshot>> {
        private List<EntitySnapshot> snapshots;
        private SnapshotSource(List<EntitySnapshot> snapshots) { this.snapshots = snapshots; }
        private void replace(List<EntitySnapshot> snapshots) { this.snapshots = snapshots; }
        @Override public List<EntitySnapshot> get() { return snapshots; }
    }
}
