package com.angellight.spacegame.server;

import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;

import com.angellight.engine.Engine;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Starts a dedicated authoritative TCP server on IPv4 loopback using the independent Engine scheduler. */
public final class ServerMain {
    private static final String HOST = "127.0.0.1";
    private static final int DEFAULT_PORT = 25565;
    private static final int UPDATES_PER_SECOND = 240;
    private static final String USAGE = "Usage: ServerMain [PORT] [--environment=solar-system|single-planet|empty-space|combat-test]; JVM option -Dspaceflight.physicsSubsteps=N overrides the shared gameplay default";

    private ServerMain() { }

    /**
     * Runs in the foreground so the hosting console can stop the JVM with Ctrl+C.
     *
     * @param arguments command-line options for the address and launcher settings
     * @throws IOException if the server transport or requested diagnostics cannot be opened
     */
    public static void main(String[] arguments) throws IOException {
        if (arguments.length == 1 && arguments[0].equals("--help")) {
            System.out.println(USAGE);
            return;
        }
        if (arguments.length > 2) {
            throw new IllegalArgumentException(USAGE);
        }
        int port = DEFAULT_PORT;
        String environmentArgument = null;
        if (arguments.length == 1 && arguments[0].startsWith("--environment=")) {
            environmentArgument = arguments[0];
        }
        else if (arguments.length > 0) {
            port = Integer.parseInt(arguments[0]);
        }
        if (arguments.length == 2) {
            environmentArgument = arguments[1];
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Server port must be between 1 and 65535");
        }
        SimulationEnvironment environment = environmentArgument != null
                ? SimulationEnvironment.fromArguments(new String[] {environmentArgument})
                : SimulationEnvironment.SOLAR_SYSTEM;

        int snapshotHz = ServerLoop.configuredSnapshotHz();
        int substeps = ServerLoop.configuredPhysicsSubsteps();
        try (TcpTransport transport = listen(port);
                ServerLoop server = new ServerLoop(GameInitializer.createWorld(environment), transport, substeps, snapshotHz)) {
            Engine engine = new Engine();
            server.configure(engine, UPDATES_PER_SECOND);
            Thread shutdown = new Thread(new Shutdown(engine, transport, server), "SpaceFlight server shutdown");
            Runtime.getRuntime().addShutdownHook(shutdown);
            System.out.printf("SpaceFlight server listening on %s:%d (%s), %d updates/s, %d physics subdivisions/tick, snapshots at %d Hz. Press Ctrl+C to stop.%n", HOST, port, environment.getArgument(), UPDATES_PER_SECOND, substeps, snapshotHz);
            engine.run();
        }
    }

    private static TcpTransport listen(int port) throws IOException {
        try {
            return TcpTransport.listen(new InetSocketAddress(HOST, port), TransportOptions.tcpDefaults());
        } catch (BindException occupied) {
            throw new IOException("Cannot listen on " + HOST + ":" + port + ". The port may already be in use.", occupied);
        }
    }

    private record Shutdown(Engine engine, TcpTransport transport, ServerLoop server) implements Runnable {
        @Override
        public void run() {
            engine.stop();
            server.close();
            transport.close();
        }
    }
}
