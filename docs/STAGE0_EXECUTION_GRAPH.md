# SpaceFlight Java execution graph — Stage 0

This is the current runtime call graph for the desktop game, dedicated client/server and headless runner. It shows the execution path from each Java `main`, rather than every import or type reference in the repository.

## Status legend

- `[error]` marks a method whose current implementation fails compilation or a verified runtime/test path.
- An untagged method is working on the current checkout's evidence.
- There are no `[error]` nodes in the paths below. Main, test and benchmark sources compile; the retained suite passes; a headless solar-system run completes; and the desktop client opens and renders the celestial scene.

## Ordered call graph

```mermaid
flowchart TD
    subgraph Desktop["Desktop launch: Main.main"]
        Main[Main.main]
        Init[GameInitializer.createWorld]
        Populate[GameInitializer.populateWorld]
        Generate[UniverseGenerator.generate]
        Contents[UniverseGenerator.generateContents]
        ServerCreate[ServerLoop constructor]
        ClientCreate[ClientLoop constructor]
        Start[Engine.start]
        ServerUpdate[ServerLoop.update]
        ClientStep[ClientLoop.step]
        FrameGet[Frame.getFrame]
        FrameDraw[Frame.draw]
        Main --> Init --> Populate --> Generate --> Contents
        Main --> ServerCreate --> Start
        Main --> ClientCreate --> Start
        Main --> FrameGet --> FrameDraw
        Start --> ServerUpdate
        Start --> ClientStep
    end

    subgraph ServerTick["Authoritative server tick"]
        Drain[ServerLoop.drainEvents]
        Begin[ConnectionManager.beginHandshake]
        Route[MessageHandler.routeMessage]
        Complete[MessageHandler.completeHandshake]
        Auth[ConnectionManager.completeHandshake]
        Observer[ObserverHandler.authenticated]
        Advance[GameSimulation.advance]
        Forces[Universe.updateForces]
        SystemForces[StarSystem.updateForces]
        BodyForces[CelestialBody.updateForces]
        Gravity[GravitySolver.updateForces]
        Integrate[PhysicsRegistry.update]
        Publish[ServerLoop.publishSnapshot]
        Create[ServerLoop.createPublication]
        Snapshot[SnapshotGenerator.publish]
        Orbit[OrbitalCalculator.calculate]
        Serialize[PacketSerializer.serialize]
        TransportOut[Transport.publishLatest]
        ServerUpdate --> Drain --> Begin
        ServerUpdate --> Route --> Complete --> Auth --> Observer
        Route --> Gameplay[MessageHandler.dispatchObserverRequest]
        Gameplay --> Time[ServerLoop.applyTimeAcceleration]
        ServerUpdate --> Advance --> Forces --> SystemForces --> BodyForces
        Advance --> Gravity --> Integrate
        ServerUpdate --> Publish --> Create --> Snapshot --> Orbit
        Create --> Serialize --> TransportOut
    end

    subgraph Observer["Authenticated observer connection"]
        ClientReceive[ClientLoop.receivePublications]
        Challenge[ClientLoop.answerChallenge]
        Handshake[Transport.send HandshakeResponsePacket]
        SnapshotIn[PacketSerializer.deserialize]
        Present[SnapshotPresentation.apply]
        Ready[ClientLoop.isReady]
        ClientReceive --> Challenge --> Handshake --> Route
        TransportOut --> ClientReceive --> SnapshotIn --> Present --> Ready
        ClientStep --> ClientReceive
    end

    subgraph Dedicated["Separate TCP launchers"]
        ServerMain[ServerMain.main]
        ServerRun[Engine.run]
        ClientMain[ClientMain.main]
        Connect[TcpTransport.connect]
        ServerMain --> Init
        ServerMain --> ServerCreate
        ServerCreate --> ServerRun --> ServerUpdate
        ClientMain --> Connect --> ClientCreate
        ClientCreate --> ClientStep
        ClientCreate --> FrameGet
    end

    subgraph Headless["Headless simulation launcher"]
        HeadlessMain[HeadlessMain.main]
        Parse[HeadlessOptions.parse]
        HeadlessRun[HeadlessMain.run]
        HeadlessLoop[HeadlessLoop.update]
        HeadlessMain --> Parse --> HeadlessRun
        HeadlessRun --> Init
        HeadlessRun --> HeadlessLoop --> Advance
    end
```

Each `GameSimulation.advance` substep prepares celestial forces, adds pairwise gravity, then integrates registered bodies. The server captures diagnostics between force preparation and integration, advances the simulation clock after each substep, and publishes snapshots only for authenticated connections. On the client, readiness means the first authenticated world snapshot has been applied; no player or spacecraft assignment is part of this path.

## Source map

- [Main.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\app\Main.java), [GameInitializer.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\GameInitializer.java), [GameSimulation.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\GameSimulation.java)
- [UniverseGenerator.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\world\UniverseGenerator.java), [Universe.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\world\Universe.java), [StarSystem.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\world\StarSystem.java)
- [ServerLoop.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\server\src\main\java\com\angellight\spacegame\server\ServerLoop.java), [MessageHandler.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\server\src\main\java\com\angellight\spacegame\server\MessageHandler.java), [ConnectionManager.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\server\src\main\java\com\angellight\spacegame\server\ConnectionManager.java)
- [GravitySolver.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\GravitySolver.java), [PhysicsRegistry.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\PhysicsRegistry.java), [SnapshotGenerator.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\snapshot\SnapshotGenerator.java)
- [ClientLoop.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\client\src\main\java\com\angellight\spacegame\client\ClientLoop.java), [SnapshotPresentation.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\client\src\main\java\com\angellight\spacegame\client\render\SnapshotPresentation.java), [Frame.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\client\src\main\java\com\angellight\spacegame\client\render\Frame.java)
- [ServerMain.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\server\src\main\java\com\angellight\spacegame\server\ServerMain.java), [ClientMain.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\client\src\main\java\com\angellight\spacegame\client\ClientMain.java), [HeadlessMain.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\server\src\main\java\com\angellight\spacegame\server\HeadlessMain.java), [HeadlessLoop.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\server\src\main\java\com\angellight\spacegame\server\HeadlessLoop.java)

## Verification

- `compileJava`, `compileTestJava` and `compileBenchmarkJava`: passed.
- `test`: 167 tests completed with no failures; 3 platform/desktop-dependent tests were skipped.
- Headless solar-system run: completed 0.5 simulated seconds over 5 updates with 3 physical bodies.
- Desktop smoke check: `app.Main.main` opened the game window and rendered the celestial scene.
