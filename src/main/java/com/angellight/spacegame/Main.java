package com.angellight.spacegame;

import java.nio.file.Path;

import com.angellight.engine.Engine;
import com.angellight.engine.EngineConfig;
import com.angellight.spacegame.inspection.InspectionPanel;
import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.ui.SaveLoadPanel;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Configures and starts SpaceFlight with its simulation loop and frame supplier. */
public final class Main {
    public static void main(String[] arguments) {
        SimulationEnvironment environment = SimulationEnvironment.fromArguments(arguments);
        GameState state = GameInitializer.create(environment);
        RenderableRegistry renderables = new RenderableRegistry();
        UIRegistry uiElements = new UIRegistry();
        SpaceShipControls controls = new PlayerControls();
        GameStateProvider states = new GameStateProvider(state);
        GameLoop gameLoop = new GameLoop(states, state.getFirstPlayer().id(), renderables, uiElements, controls, GameLoop.PHYSICS_SUBSTEPS);
        new InspectionPanel(uiElements, gameLoop.getInspection());
        new SaveLoadPanel(uiElements, gameLoop, new SaveStorage(saveDirectory()));
        Frame frames = new Frame(renderables, uiElements, gameLoop.getCamera());

        Engine engine = new Engine();
        engine.setConfig(new EngineConfig("SpaceFlight", true));
        engine.setSimulationLoop(gameLoop);
        engine.setRenderFrameSupplier(frames);
        engine.start();
    }

    private static Path saveDirectory() {
        String override = System.getProperty("spaceflight.saveDirectory");
        if (override != null) return Path.of(override);
        return Path.of(System.getProperty("user.home"), "SpaceFlight", "saves");
    }
}
