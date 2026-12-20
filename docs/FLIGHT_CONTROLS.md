# Starter flight controls

Each authenticated player receives a beam and nine independently simulated thrusters. The server validates signed throttle requests against the player's assigned component IDs.

| Motion | Positive | Negative |
| --- | --- | --- |
| Local X translation | D | A |
| Local Y translation | W | S |
| Local Z translation | E | Q |
| Local X rotation | I | K |
| Local Y rotation | J | L |
| Local Z rotation | U | O |

Rotation uses opposing thruster commands. Releasing a key sets its requested throttle to zero. Shift and Control suppress flight input. Disconnecting disables the assigned thrusters and leaves the construction in the world.

Use the arrow keys and Page Up/Page Down to move the camera. Control + left drag rotates the view, and the wheel changes distance. Space toggles following, Tab and Backspace cycle targets, and left click selects a visible component. F4 toggles scene diagnostics. F3 toggles network diagnostics.
