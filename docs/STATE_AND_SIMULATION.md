# Authoritative state and simulation

## Ownership

`GameState` owns the universe, identity allocator, physical and collision
registries, construction registry, environment and simulation clock.
`GameInitializer.createWorld` generates celestial contents. The server creates
starter components after a successful handshake. The headless runner uses the
same simulation without creating a client or joining a player.

Construction components own their physical state. The construction registry
handles component and connection identities and explicit enrollment in physics
and collision detection. A connection describes two local attachment points.
The starter beam and two force components are connected by two points per
thruster. There is no aggregate spacecraft entity.

A shared translating reference frame follows the planet's center while keeping
its axes aligned with the universe. This keeps attachment coordinates precise
at orbital distances. The simulation subtracts the anchor's force-derived
acceleration from components in that frame. The frame is created when the
first construction is spawned around the planet.

## Simulation

`GameSimulation.advance` divides the requested duration into physics intervals.
Each interval prepares component forces, adds gravity and translating-frame
acceleration corrections, and prepares connection reactions. Physics integrates
forces and motion, and the rigid response solver resolves contacts and
connection corrections. The optional observer samples the final interval's
prepared forces. The simulation clock advances after each completed interval.

`ServerLoop` processes transport events on its update thread. Each verified
connection receives the IDs of its beam and thrusters. The server validates
control requests against that connection's assignment. Disconnect clears the
thruster settings and revokes the assignment while leaving the components in
the world. Reconnection creates a new construction.

`SnapshotGenerator` captures physical state and local geometry. The client
reconciles generic geometry renderables by identity and follows the assigned
beam. Input and camera state remain local to the client.

## Persistence

Celestial-only states can be saved and loaded. Construction components,
connections and their reference frames are not yet serialized, so saving a
world containing them is rejected. Loading a celestial-only world replaces
the authoritative state and creates fresh assignments for connected clients.

See [transport](TRANSPORT.md) for the connection flow and
[contact model](CONTACT_MODEL.md) for collision response details.
