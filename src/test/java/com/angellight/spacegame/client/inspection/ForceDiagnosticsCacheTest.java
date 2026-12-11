package com.angellight.spacegame.client.inspection;

import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Kind;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

class ForceDiagnosticsCacheTest {
    private static final MouseInput MOUSE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void disabledIsFreeOfGravityCalculationsAndRefreshUsesWallTimeWithImmediateSelectionInvalidation() {
        Scene scene = new Scene(SimulationEnvironment.SOLAR_SYSTEM);
        assertTrue(scene.inspection.getForceBreakdown().isEmpty());
        assertEquals(0, scene.inspection.getDiagnosticCalculationCount());
        scene.inspection.setDetailedForcesEnabled(true);
        ForceBreakdownSnapshot first = scene.inspection.getForceBreakdown().orElseThrow();
        assertEquals(1, scene.inspection.getDiagnosticCalculationCount());
        scene.clock.nanos = 1_000_000_000;
        assertSame(first, scene.inspection.getForceBreakdown().orElseThrow(), "unchanged publication needs no recalculation even after deadline");
        scene.advance();
        ForceBreakdownSnapshot next = scene.inspection.getForceBreakdown().orElseThrow();
        assertNotSame(first, next);
        scene.clock.nanos += 50_000_000;
        scene.advance();
        assertSame(next, scene.inspection.getForceBreakdown().orElseThrow());
        assertTrue(next.context().update() < scene.inspection.get().context().update());
        scene.inspection.relativeToUniverse();
        ForceBreakdownSnapshot universe = scene.inspection.getForceBreakdown().orElseThrow();
        assertTrue(universe.reference().isEmpty());
        assertNotSame(next, universe);
        scene.inspection.observe(scene.loop.getEntitySnapshots().get(0).identity().id());
        assertNotEquals(universe.observed(), scene.inspection.getForceBreakdown().orElseThrow().observed());
        scene.inspection.setDiagnosticRefreshHz(20);
        assertEquals(20, scene.inspection.getDiagnosticRefreshHz());
        scene.inspection.getForceBreakdown();
        long count = scene.inspection.getDiagnosticCalculationCount();
        scene.inspection.setDetailedForcesEnabled(false);
        scene.advance();
        scene.clock.nanos += 2_000_000_000;
        assertTrue(scene.inspection.getForceBreakdown().isEmpty());
        assertEquals(count, scene.inspection.getDiagnosticCalculationCount());
    }

    @Test
    void diagnosticsDoNotChangeAnyPhysicalResultsInAnyEnvironment() {
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            Scene baseline = new Scene(environment);
            Scene detailed = new Scene(environment);
            detailed.inspection.setDetailedForcesEnabled(true);
            for (int frame = 0; frame < 24; frame++) {
                baseline.advance();
                detailed.advance();
                baseline.inspection.getForceBreakdown();
                detailed.inspection.getForceBreakdown();
                assertSamePhysics(baseline.loop.getEntitySnapshots(), detailed.loop.getEntitySnapshots());
                baseline.clock.nanos += 1_000_000_000 / 60;
                detailed.clock.nanos += 1_000_000_000 / 60;
            }
            assertEquals(0, baseline.inspection.getDiagnosticCalculationCount());
            assertTrue(detailed.inspection.getDiagnosticCalculationCount() >= 3);
            assertTrue(detailed.inspection.getDiagnosticCalculationCount() <= 4);
        }
    }

    @Test
    void pausedCommandsCannotBeMistakenForPreviouslyAppliedPropulsion() {
        Scene scene = new Scene(SimulationEnvironment.EMPTY_SPACE);
        scene.advance();
        EntitySnapshot moving = scene.loop.getPlayerSnapshot();
        ForceSampleSnapshot sample = moving.component(ForceSampleSnapshot.class).orElseThrow();
        assertEquals(0.25, sample.propulsion().length(), 1e-12);
        assertTrue(sample.simulationSeconds() < moving.context().simulationSeconds());
        scene.controls.paused = true;
        scene.advance();
        EntitySnapshot paused = scene.loop.getPlayerSnapshot();
        assertSame(sample, paused.component(ForceSampleSnapshot.class).orElseThrow());
        assertEquals(SnapshotVector.ZERO, paused.component(ShipSnapshot.class).orElseThrow().appliedThrust());
        scene.inspection.setDetailedForcesEnabled(true);
        ForceBreakdownSnapshot data = scene.inspection.getForceBreakdown().orElseThrow();
        assertEquals(sample.propulsion(), ForceDiagnosticsTest.kind(data, Kind.PROPULSION).observedForce());
        assertEquals(sample.force(), data.recordedTotal().orElseThrow().observedForce());
        assertEquals(SnapshotVector.ZERO, ForceDiagnosticsTest.kind(data, Kind.OTHER_APPLIED).observedForce());
    }

    @Test
    void invalidDiagnosticRatesAreRejectedWithoutAffectingTheSelection() {
        Scene scene = new Scene(SimulationEnvironment.EMPTY_SPACE);
        EntitySnapshot selected = scene.inspection.get();
        for (double rate : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY, 0.01, 61}) {
            assertThrows(IllegalArgumentException.class, new SetRate(scene.inspection, rate));
        }
        assertSame(selected, scene.inspection.get());
        assertEquals(10, scene.inspection.getDiagnosticRefreshHz());
    }

    private static void assertSamePhysics(List<EntitySnapshot> expected, List<EntitySnapshot> actual) {
        assertEquals(expected.size(), actual.size());
        for (int index = 0; index < expected.size(); index++) {
            assertEquals(expected.get(index).physics(), actual.get(index).physics());
            assertEquals(expected.get(index).component(ForceSampleSnapshot.class), actual.get(index).component(ForceSampleSnapshot.class));
        }
    }

    private static final class Clock implements LongSupplier {
        private long nanos;
        @Override public long getAsLong() { return nanos; }
    }

    private record Source(GameLoop loop) implements Supplier<List<EntitySnapshot>> {
        @Override public List<EntitySnapshot> get() { return loop.getEntitySnapshots(); }
    }

    private static final class Controls implements SpaceShipControls {
        private boolean paused;
        @Override public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView player) {
            return paused ? SpaceShipIntent.NONE : new SpaceShipIntent(0.05, 0.5);
        }
        @Override public float collectTimeAcceleration(KeyboardState keyboard) { return paused ? 0 : 1; }
    }

    private static final class Scene {
        private final Controls controls = new Controls();
        private final GameLoop loop;
        private final Clock clock = new Clock();
        private final EntityInspection inspection;
        private Scene(SimulationEnvironment environment) {
            loop = new GameLoop(new GameStateProvider(com.angellight.spacegame.TestWorlds.create(environment)), 1, new RenderableRegistry(), new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
            inspection = new EntityInspection(new Source(loop), loop.getPlayerSnapshot().identity(), clock);
        }
        private void advance() { loop.step(1d / 240, new KeyboardState(), MOUSE); }
    }

    private static final class SetRate implements org.junit.jupiter.api.function.Executable {
        private final EntityInspection inspection;
        private final double rate;
        private SetRate(EntityInspection inspection, double rate) { this.inspection = inspection; this.rate = rate; }
        @Override public void execute() { inspection.setDiagnosticRefreshHz(rate); }
    }
}
