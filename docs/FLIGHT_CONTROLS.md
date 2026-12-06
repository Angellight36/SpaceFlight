# Spacecraft flight controls

SpaceFlight maps one captured mouse drag to a forward-thrust request and a
heading target. The client interprets the pointer gesture; the authoritative
server runs the flight controller, allocates the mounted thrusters and applies
the resulting physical forces.

## Mouse gesture

Press either mouse button on otherwise unoccupied space to capture the pointer.
The initial screen coordinates and camera orientation are recorded once. The
vector from that point to the current pointer determines both requested heading
and thrust power. The ship's screen position is not part of the calculation.
Camera translation, tracking and zoom therefore do not change an otherwise
identical gesture. Captured camera orientation rotates the gesture into a
world-space heading; later camera rotation does not chase or change that target.

The default full-thrust distance is 200 screen pixels and the dead zone is 4
pixels. Both values can be configured through `PlayerControls` constructors.
Power increases linearly with distance up to the spacecraft's 5 N requested
maximum. The server validates the normalized power and finite heading values.
Releasing the captured button or losing its interaction sends a zero-power
intention. It clears commanded thrust but does not erase existing linear or
angular momentum.

The on-screen arrow is anchored at the original press point, uses the requested
world heading transformed into the current view, and has a length proportional
to requested power. Its length is capped at the configured full-thrust distance.

## Camera and weapon gestures

Hold **Ctrl** and drag with the primary mouse button to rotate the camera. Hold
**Ctrl+Shift** during the drag to snap the offset in 45-degree increments. The
rotation gesture is captured by the camera control before the fallback flight
gesture, so it does not also command thrust. The relative camera offset is
preserved when orientation lock is enabled, disabled or moved to another target.
Press **R** to toggle orientation lock; **T** and **Y** choose the next and
previous orientation target. Camera pan, zoom and target selection remain local
client state.

Press **F** to request one projectile shot. A repeated hold does not repeat-fire;
release and press again for another request. The request contains only the
assigned spacecraft ID and a sequence number. The server checks assignment,
wreck state, sequence, rate limits and the global projectile cap, and selects
the physical launch parameters. Weapon firing is independent of the mouse flight
gesture.

## Server steering and allocation

`FlightController` calculates the shortest signed heading error and requests
torque using a proportional-derivative law:

```text
requested torque = moment of inertia * (Kp * heading error - Kd * relative angular velocity)
```

The starter gains are `Kp = 9 s^-2` and `Kd = 6 s^-1`. They are held in
`FlightController.Configuration` and serialized with each spacecraft. The
derivative term uses angular velocity relative to the requested heading
reference. Current mouse intents target the stationary universe frame. There is
no integral term, direct orientation change or angular-velocity clamp.

`ThrusterAllocator` fits requested forward force and steering torque using the
spacecraft's mounted thruster directions, moment arms and individual maximum
forces. A weighted bounded fit favors steering authority while respecting each
thruster limit and the total requested thrust budget. The current two-engine
arrangement cannot create pure rotation: turning requires unequal forward
thrust, and releasing the mouse turns both engines off. The server owns this
calculation, so a client cannot command torque or exceed the actual mounted
engine ratings.

The two starter engines each have a 2.5 N rating and are mounted 0.28 m from the
centerline. The arrangement's maximum torque is therefore 0.7 N m in either
direction when all available thrust is directed through one engine. This is a
physical limit, not a controller gain.

## Response checks

The automated response test starts at 1.1 rad, targets 0.4 rad, starts with
angular velocity -0.35 rad/s, and applies 70% power in empty space. It runs at
1, 10 and 100 physics subdivisions and time multipliers 0.25x, 1x and 4x. With
the starter gains, measured settling time was 2.12–2.17 simulated seconds,
maximum overshoot was 0 rad, final heading error was below 5.1e-9 rad, and final
angular speed was below 1.3e-8 rad/s. Settling means both heading error and
absolute angular speed fell below 0.02 rad and 0.02 rad/s, respectively. Peak
absolute angular speed in those nine cases stayed below 0.796 rad/s. Separate
1x runs beginning at -0.8 rad/s (toward the target) and +0.8 rad/s (away from
it) settled in 2.03 s and 2.34 s, respectively, without overshoot; their peak
absolute speeds were 0.885 rad/s and 0.829 rad/s.

These are deterministic controller checks, not live multiplayer latency or
human usability measurements. Collision forces, saturation during contact,
other spacecraft geometries and hand-tuned gains still need gameplay tuning.
The two fixed starter thrusters also cannot turn without translating. Manual
gameplay verification remains outstanding; milestone 10.9 is still open.
