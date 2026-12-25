# Construction and flight controls

## Build a first craft

1. Run SpaceFlight and press **F2**. The client opens a beam preview at your assigned orbit site.
2. Press **Enter** to place the beam. The client follows your new part. Press **F** to build in its frame.
3. Press **5** for a thruster. Tap **S** five times at the default 0.1 m increment to place it on the beam's lower face. Press **Enter**.
4. Click the beam, press **T**, then click the thruster and press **R** to add three attachment points.
5. Press **C** twice on the selected thruster to bind it to **W/S**. Press **F2** to switch to flight, then hold **W**.
6. Add another off-center thruster and bind it to a second channel to experiment with torque.

Camera and construction axes are independent. A component preview sticks to its selected construction frame while you pan or orbit the view. The preview turns red when the server rejects placement. Read the feedback line before retrying.

## Construction keys

| Key | Operation |
| --- | --- |
| F2 | Switch between construction and flight |
| 1–6 | Beam, plate, block, sphere, thruster, strut |
| N | Preview the current part |
| F / G / 0 | Use the selected frame, your orbit site, or the universe |
| D/A, W/S, E/Q | Move the preview along frame X, Y, Z |
| I/K, J/L, U/O | Rotate about frame X, Y, Z |
| X, brackets | Toggle snapping and change the position increment |
| Enter / Esc | Confirm or cancel the preview |
| M | Preview an explicit relocation of the selected unconnected leaf |
| T | Mark the selected first endpoint |
| P / H / R | Connect the marked and selected parts with one, two, or three points |
| Shift + P/H/R | Use the marked surface hit instead of suggesting a shared face |
| Y / Shift + Y | Remove the pair's connections or its newest individual point |
| Delete | Remove the selected part and its incident connections |
| C / V | Cycle input bindings, including unbound, or reverse the input |
| B | Cycle a thruster's physical direction through its six local axes |
| Minus / Equals | Decrease or increase maximum thrust by 100 N |

Rigid and hinge commands require a shared contact patch. Use point mode for isolated contact, such as two touching spherical components. You can edit your own parts. Celestial bodies are public placement frames. Repositioning preserves the component origin's inertial velocity, acceleration, and angular motion and applies the specified new pose.

## Flight and camera

Each of **D/A**, **W/S**, **E/Q**, **I/K**, **J/L**, and **U/O** is a separate signed channel. A channel can operate several thrusters with independently chosen polarities. **F6/F7** apply signed input to the selected thruster. **Control** and **Shift** suspend flight input.

Use the **arrow keys** and **Page Up/Page Down** to pan. **Control + left drag** rotates the camera. The mouse wheel changes distance. **Space** toggles following. **Tab/Backspace** cycle current targets. **F4** toggles geometry diagnostics. **F3** toggles networking diagnostics. Outside construction mode the brackets change time acceleration.

## Save and load

Use the desktop **Save games** panel to save a new world, select a save, load it, or confirm an overwrite. After reload, the first authenticated local session receives edit and control access to the loaded parts. Release held flight keys before giving new thrust input.
