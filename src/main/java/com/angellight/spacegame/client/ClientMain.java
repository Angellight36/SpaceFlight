package com.angellight.spacegame.client;

import java.io.IOException;
import java.net.InetSocketAddress;

import com.angellight.engine.Engine;
import com.angellight.engine.EngineConfig;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.InspectionPanel;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Opens the snapshot viewer for a running SpaceFlight TCP server. */
public final class ClientMain {
    private ClientMain() { }

    /**
     * Opens a viewer against the given host and port.
     *
     * @param arguments command-line options for the address and launcher settings
     * @throws IOException if the connection to the server cannot be established
     */
    public static void main(String[] arguments) throws IOException {
        if (arguments.length != 2) {
            throw new IllegalArgumentException("Usage: ClientMain HOST PORT");
        }
        InetSocketAddress address = new InetSocketAddress(arguments[0], Integer.parseInt(arguments[1]));
        TcpTransport transport = TcpTransport.connect(address, TransportOptions.tcpDefaults());
        try {
            RenderableRegistry renderables = new RenderableRegistry();
            Camera camera = new Camera(renderables, new WorldScale(SimulationEnvironment.SOLAR_SYSTEM.getInitialPixelsPerWorldUnit()));
            UIRegistry uiElements = new UIRegistry();
            ClientLoop client = new ClientLoop(transport, renderables, camera, uiElements);
            new InspectionPanel(uiElements, client.getInspection(), client);
            Engine engine = new Engine();
            engine.setConfig(new EngineConfig("SpaceFlight Client", true));
            engine.setSimulationLoop(client);
            engine.setRenderFrameSupplier(new Frame(renderables, uiElements, camera));
            engine.setOnStopped(transport::close);
            engine.start();
        } catch (RuntimeException | Error failure) {
            transport.close();
            throw failure;
        }
    }
}
