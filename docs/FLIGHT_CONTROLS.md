# Starter construction controls

Each authenticated connection receives one starter construction. The server
returns the structural beam ID for camera tracking and the IDs of that
construction's two `ForceComponent` thrusters. The client sends a small
`ComponentControlPacket` for a component ID when its requested throttle changes.

## Keyboard controls

- **W** requests 100% throttle for both thrusters.
- **A** requests 100% throttle for the right thruster.
- **D** requests 100% throttle for the left thruster.
- Combined key inputs activate the union of their thrusters.
- With no thrust key held, both thrusters are set to 0%.

Starter thrusters accept only nonnegative throttle from 0 through 1. The generic
`ForceComponent` supports signed throttle from -1 through 1 for other uses.
Shift or Control suppresses the keyboard thrust request during camera
interactions. Existing camera controls remain local to the client.

## Force and rotation

Both thrusters generate force in the same body-local forward direction. Their
application points are offset from the structural beam centerline. Each thruster
is attached to the beam at two distinct connection points, so it cannot rotate
independently. Equal thrust produces translation. Unequal thrust creates rotation
through the off-center force and connection response. There is no direct torque
input, artificial rotation, automatic stabilization, automatic braking or thrust
allocation.

## Authority and disconnects

The server creates components, assigns authorized IDs and applies requested
throttle. It validates authentication, assigned component ID, component type and
the starter operating range. Invalid and unauthorized requests are ignored. On
disconnect, the server sets the assigned manual thrusters to zero and revokes the
connection's assignment. The construction and its components remain in the
world and continue their physical motion.

`ComponentControlIntegrationTest` checks authorization, negative throttle
rejection and disconnect behavior. `TcpComponentControlTest` connects two TCP
clients and verifies that separate keyboard input controls separate
constructions. Those tests cover the network and simulation path without
validating human usability or a live desktop session.
