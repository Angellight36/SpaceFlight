package com.angellight.spacegame;

import javax.swing.SwingUtilities;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.window.backend.swing.SwingWorldHost;
import com.angellight.engine.render.transform.WorldScale;

import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.camera.CameraControls;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.GridControls;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.WorldGrid;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.render.PhysicsHud;
import com.angellight.spacegame.render.OrbitOverlay;
import com.angellight.spacegame.render.OrbitControls;
import com.angellight.spacegame.inspection.EntityInspection;
import com.angellight.spacegame.inspection.InspectionView;

/** Configures and starts SpaceFlight with its simulation loop and frame supplier. */
public final class Main {
    public static void main(String[] arguments) {
        SimulationEnvironment environment = SimulationEnvironment.fromArguments(arguments);
        SwingUtilities.invokeLater(new Startup(environment));
    }

    /** Uses Engine's existing host directly so the game can compose native controls into its view. */
    private static final class Startup implements Runnable, SwingWorldHost.Step {
        private final SimulationEnvironment environment;
        private SimulationLoop simulation;

        private Startup(SimulationEnvironment environment) {
            this.environment = environment;
        }

        @Override
        public void run() {
            PhysicsRegistry physicsRegistry = new PhysicsRegistry();
            RenderableRegistry renderables = new RenderableRegistry();
            SpaceShipControls controls = new PlayerControls();
            GameLoop gameLoop = new GameLoop(physicsRegistry, renderables, controls, environment);
            Camera camera = new Camera(renderables, new WorldScale(environment.getInitialPixelsPerWorldUnit()));
            WorldGrid grid = new WorldGrid();
            OrbitOverlay orbit = new OrbitOverlay();
            EntityInspection inspection = new EntityInspection(gameLoop);
            simulation = new OrbitControls(orbit, new GridControls(grid, new CameraControls(camera, gameLoop)));
            Frame frames = new Frame(renderables, camera, grid, new PhysicsHud(inspection), orbit);
            InspectionView view = new InspectionView(frames, inspection);
            SwingWorldHost host = new SwingWorldHost("SpaceFlight", view, true, this, simulation.getRunCondition());
            try {
                host.open();
            } catch (RuntimeException | Error failure) {
                host.close();
                throw failure;
            }
        }

        @Override
        public void update(double seconds, KeyboardState keyboard, MouseInput mouse) {
            simulation.step(seconds, keyboard, mouse);
        }
    }
}
