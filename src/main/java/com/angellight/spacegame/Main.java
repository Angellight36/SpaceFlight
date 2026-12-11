package com.angellight.spacegame;

import java.nio.file.Path;

import com.angellight.engine.Engine;
import com.angellight.engine.EngineConfig;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.InspectionPanel;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.server.LocalSaves;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.client.ui.SaveLoadPanel;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Starts the desktop client and a separately scheduled in-process server. */
public final class Main {
    /**
     * Launches the desktop client alongside its in-process authoritative server.
     *
     * @param arguments empty array for the solar system, or one {@code --environment=} option
     */
    public static void main(String[] arguments) {
        SimulationEnvironment environment = SimulationEnvironment.fromArguments(arguments);
        RenderableRegistry renderables = new RenderableRegistry();
        UIRegistry uiElements = new UIRegistry();
        InProcessTransport serverTransport = InProcessTransport.listen(TransportOptions.DEFAULT);
        Transport clientTransport = serverTransport.connect();
        ServerLoop server = new ServerLoop(GameInitializer.createWorld(environment), serverTransport, ServerLoop.configuredPhysicsSubsteps(), ServerLoop.configuredSnapshotHz());
        Camera camera = new Camera(renderables, new WorldScale(environment.getInitialPixelsPerWorldUnit()));
        ClientLoop client = new ClientLoop(clientTransport, renderables, camera, uiElements);
        LocalSaves saves = new LocalSaves(server, client, new SaveStorage(saveDirectory()));
        new InspectionPanel(uiElements, client.getInspection(), client);
        new SaveLoadPanel(uiElements, saves);
        Frame frames = new Frame(renderables, uiElements, camera);

        Engine serverEngine = new Engine();
        server.configure(serverEngine, 240);
        Engine engine = new Engine();
        engine.setConfig(new EngineConfig("SpaceFlight", true));
        engine.setSimulationLoop(client);
        engine.setRenderFrameSupplier(frames);
        Shutdown shutdown = new Shutdown(serverEngine, engine, clientTransport, serverTransport, saves, server);
        serverEngine.setOnStopped(shutdown);
        engine.setOnStopped(shutdown);
        try {
            serverEngine.start();
            engine.start();
        } catch (RuntimeException | Error failure) {
            shutdown.run();
            throw failure;
        }
    }

    private record Shutdown(Engine server, Engine client, Transport connection, Transport listener, LocalSaves saves, ServerLoop serverLoop) implements Runnable {
        @Override
        public void run() {
            server.stop();
            serverLoop.stopDiagnosticRecording();
            connection.close();
            listener.close();
            saves.close();
            client.stop();
        }
    }

    private static Path saveDirectory() {
        String override = System.getProperty("spaceflight.saveDirectory");
        if (override != null) {
            return Path.of(override);
        }
        return Path.of(System.getProperty("user.home"), "SpaceFlight", "saves");
    }
}
