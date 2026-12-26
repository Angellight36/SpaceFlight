# 4. Input devices and player intent

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: world](03-world.md) · [Next: camera](05-camera.md)

## From device to operation

A keyboard key or mouse button is a discrete input. Its **pressed** and **released** states are edges, while **held** is a level between them. Typematic key repeat makes the OS deliver repeated press events during a hold. A mouse also supplies an absolute pointer position, a relative movement amount, and wheel increments. Absolute position is useful for clicking a widget. Relative motion is useful for rotation, where retaining a larger desktop position has no inherent meaning. SpaceFlight computes a displacement from the initial drag position and does not capture relative hardware motion.

A gamepad adds buttons, a directional pad that behaves like discrete direction buttons, two-axis sticks, and typically analog triggers. An **axis** is a continuous sample such as a signed displacement in [-1,1], or trigger travel in [0,1]. A **dead zone** maps small stick offsets to zero to handle center drift. For example, a radial dead zone of 0.2 can map vector magnitude 0.5 to `(0.5−0.2)/(1−0.2)=0.375` while preserving direction. A response curve can provide finer motion near center. Device identification, connect/disconnect, focus and data sample time matter even when no world state changes.

**Events** convey transitions when the OS/backend delivers them. **Polling** asks for current state on a schedule. Storing event-updated levels and polling them combines both. A fast press and release between samples may disappear from the polled levels. Ordered edges are valuable for irreversible confirms and menu actions. Levels are useful for continuous thrust or motion. A wheel delta is an accumulated event quantity, which should be consumed once even when a scheduler catches up with multiple fixed steps.

In a device-independent design, a **binding** maps a control to an **action** or axis in a **context**. A sampled action or axis can express **player intent**, which an adapter turns into a **gameplay command**. The server then performs the authoritative operation. The code has key identifiers, sampled levels, press anchors, per-consumer edge state, six named thrust channels and typed edit requests. It has no shared rebindable action map, context stack, or general intent record between device sampling and all client features. A packet expresses gameplay intent for a subset of the actions. Camera and selection remain local.

## The pinned Engine input path

The relevant Engine paths under `src/main/java/com/angellight/engine/` are `input/backend/awt/{AwtKeyboardMapper,InputHandler}.java`, `input/{KeyboardKey,KeyboardState,MouseState,MouseInput,MouseButton}.java`, `window/backend/swing/SwingWorldHost.java`, and `SimulationLoop.java`. The sibling source was compared to the pin as described in the [index](ARCHITECTURE_ONBOARDING.md#investigation-baseline).

1. With input enabled, `SwingWorldHost.open` attaches AWT listeners to a focusable `WorldView`. `InputHandler.keyPressed/keyReleased` translate supported key codes to `KeyboardKey` and change held levels. Repeating a press writes the same held state. Unknown codes and typed text do not become gameplay input.
2. Mouse events update canvas-local pixels, inside status and the first press anchor per held button. `mouseClicked` does not queue a click. Movement updates the last point, and wheel events accumulate precise rotation. Focus loss, window deactivation and mouse exit clear the relevant held input. Mouse exit clears the pointer state and buttons independently of the keyboard.
3. On each fixed step, `currentMouseInput` copies pointer values and held buttons, consumes the wheel accumulator, and converts screen locations through the Engine's **2D** `WorldView.screenToWorld`. It carries screen pixels as well. A press preserves its event-time screen coordinates, with world conversion when the host samples it. The same mutable `KeyboardState` object is passed each step. `MouseInput` is a new value-like sample. Neither is a persistent input log.
4. `SimulationLoop.step(dt, keyboard, mouse)` runs on the EDT with AWT delivery and painting. The Engine does not decide which click belongs to a SpaceFlight widget, how a key is bound, or what gets sent over the network. The state API exposes keys, button state, press position, position-known flags, screen and 2D world coordinates, and wheel rotation. Screen coordinates feed SpaceFlight's own 3D picker.

```mermaid
flowchart LR
    D[OS device events] --> A[AWT InputHandler on EDT]
    A --> K[KeyboardState and MouseState]
    K --> H[SwingWorldHost step and MouseInput]
    H --> C[ClientLoop]
    C --> UI[UIRegistry pointer capture]
    UI --> CP[Camera drag or scene picking or widget]
    C --> CAM[Camera key levels and target edges]
    C --> W[Workshop pose and flight sampling]
    W --> R[Typed construction request]
```

## SpaceFlight's control contexts

[`ClientLoop.step`](../../client/src/main/java/com/angellight/spacegame/client/ClientLoop.java) receives publications first, samples debug and network toggles, routes pointer input through `UIRegistry`, runs widget updates, then updates camera, workshop and time requests. Optional training throttle sampling is a further path. `UIRegistry` consumes pointer interactions by target and returns unclaimed wheel input. The keyboard is read independently, with no reusable focus/context policy consuming keys on behalf of menus.

| Context | What changes meaning |
| --- | --- |
| Camera always | Arrows and Page Up/Down move, Tab/Backspace choose a follow target and Space toggles follow. These still work in construction. Control enables primary-drag capture where eligible widgets have not claimed the target. |
| Workshop outside build | The six signed key pairs and F6/F7 produce throttles. Shift and Control disable sandbox flight; a newly initialized session arms after those flight controls read neutral. |
| Workshop in build | F2 toggles while ready. With no Control and no pending edit, the preview and editing shortcuts run. Holding a motion pair moves a ghost only when it exists. When there is no ghost, attachment, removal, and configuration keys are available. The process of leaving flight makes workshop send zero for changed held channels. |
| Brackets | Open bracket raises requested warp in flight; close lowers it to a floor of zero. In build the same keys decrease/increase placement increment respectively. `ClientLoop` checks the workshop mode after `WorkshopControls.step`, so a mode transition and another key in the same sample can interact. |
| Widgets and dropdowns | Pointer hit and capture change. An open popup extends its widget's pointer hit region. There is no global keyboard modal. Scrolling a widget can consume wheel input which otherwise zooms the camera. |
| Training only | `ThrustControls.read` uses the same signed pairs to target assigned components. Shift or Control zeros them, but the separate `ClientLoop` assignment path has no workshop build-mode check. Regular launchers do not attach a training assignment. |

The complete control table is [appendix E](14-reference.md#e-current-controls). The HUD is not a binding registry. `WeaponControls.collectFireRequest` maps F in isolation, but has no active client call chain. There is no active fire conflict with the construction frame shortcut.

## Levels, edges and timing

Camera movement integrates `secondsPerStep` and current direction on each client step. Camera drag uses a rotation from captured press to latest location. Preview movement uses a repeat timer for stepped offsets and a time-scaled rate when stepping is disabled. Discrete commands such as placement use locally tracked rising edges. Save buttons queue actions from widget capture and process them on UI update. The event timestamp, client step, server tick and displayed paint are different boundaries.

Flight computes `desired = positiveHeld − negativeHeld` and sends only changed signed settings. A successful queue offer updates the client cache. A release sends zero and is retried on later eligible client steps if queueing failed. `ConstructionService.throttle` holds the accepted value on the thruster until an overriding request, configuration reset, world replacement or disconnect. There is no per-tick refresh or held-command lease. Manual and channel throttle can address the same thruster, and releasing either can overwrite the other. Server acceptance and rendering the resulting pose lag behind sampling. On disconnect the server zeros the retained thrusters even if the release never arrived. [Walkthroughs B–F and I](12-walkthroughs.md) trace the concrete threading and state transitions.

## Controller support today and what it would cross

Source and dependency inspection found keyboard and mouse acquisition only in the pin, sibling Engine and SpaceFlight. No production gamepad provider, hotplug handling, analog calibration, keyboard remapping, or controller menu navigation is wired. AWT supplies keyboard/mouse events here. A future Java gamepad layer would need a device API or native platform backend able to enumerate controllers, handle connection/removal and expose stable per-device button and axis samples. Xbox-style and PlayStation-style controllers have comparable concepts and can report different labels, axis ordering, ranges and mappings. Generic pads need a mapping and calibration policy. An optional adapter could live beside or outside Engine depending on intended reuse.

SpaceFlight already accepts fractional throttle in a packet. Feeding that from a stick or trigger would require client-side intent composition and changed-value/rate policy rather than new force math. Analog camera movement would scale a direction by magnitude instead of normalizing every nonzero input to full speed. Analog rotation would integrate angular velocity per sampled time rather than compute a drag displacement. Both can use the current camera state with different controls.

Simultaneous devices require an explicit rule such as maximum magnitude, sum-and-clamp, or last active device for each axis, and a rule for conflicting actions. Rebinding needs stored profiles, device/display labels, and conflict/context handling. Disconnect should neutralize a removed device's axes while preserving inputs sourced by devices still connected; a lost gamepad and a lost network peer are different events. Menu navigation needs focus and directional/confirm/cancel actions. Current widgets offer callbacks but the pointer capture registry provides no focus graph. [UI consequences](07-interaction.md#controller-compatible-ui).
