# 5. Camera mathematics and interaction

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: input](04-input.md) · [Next: rendering](06-rendering.md)

A camera is a coordinate frame used to observe the scene. Its controller decides which inputs move that frame and which game objects it follows. SpaceFlight's [`Camera`](../../client/src/main/java/com/angellight/spacegame/client/camera/Camera.java) represents a pivot, orientation and distance using retained replica frames. [`CameraControls`](../../client/src/main/java/com/angellight/spacegame/client/camera/CameraControls.java) supplies the principal input policy, but workshop, publication intake and training assignment also drive the camera.

## View, lens and pivot

The default axes are local +X right, +Y up and +Z forward. A unit quaternion `q` maps camera axes into root axes. Rotating the three basis vectors by `q` gives the current right, up and forward. To express an object relative to the camera, subtract the camera origin and apply the inverse rotation. A perspective lens divides by depth. An orthographic lens uses parallel projection so an object's size is independent of depth. Perspective requires a near plane ahead of the camera to avoid division by zero. A conventional finite far plane clips large depths. The field of view describes the angle subtended by the viewport about its center. The aspect ratio `W/H` relates horizontal and vertical fields.

The SpaceFlight camera stores pivot `F_a` in anchor `a`, orientation `q` in root axes and scale `s` in pixels per world unit **at the pivot**. It uses `d = 600/s` as eye-to-pivot distance. Conceptually the eye sits `d` behind the pivot along camera forward. In implementation [`SceneRenderer.toView`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneRenderer.java#L107) resolves small coordinates into the anchor, subtracts the pivot, rotates axes into view and adds `d` to view Z. The Engine's `Bounds` adapter exposes the pivot X/Y to the old 2D viewport. Engine's 2D camera does not determine the resulting perspective transform.

```mermaid
flowchart LR
    V[Component vertex] --> A[Resolve into focus anchor]
    A --> F[Subtract local focus]
    F --> Q[Rotate anchor axes into view]
    Q --> Z[Add eye to pivot distance on view Z]
    Z --> P[Project to screen pixels]
```

For `s = 72`, distance is about 8.33 m. A 1 m object in the pivot plane spans 72 pixels. Moving the same width to double its view depth halves its screen width. At 800×600, focal length 600 px gives horizontal field `2 × atan(400/600) ≈ 67.4°` and vertical `2 × atan(300/600) ≈ 53.1°`. Focal length remains 600 px during resize, so widening to 1280 px changes the horizontal angle to about 93.7°. Zoom changes `d`, not focal length. `near = max(10⁻⁹, d × 10⁻⁵)`, giving about 83 µm at the construction scale. No finite far clipping plane appears in the current raster path.

## What each controller action changes

- **Movement.** `CameraControls.update` samples the six directional keys, subtracts opposites and normalizes triples so diagonal speed equals straight speed. It moves the pivot by `d * dt` meters per step in camera axes. At `s = 72` and 240 Hz, a single direction moves about 0.0347 m per step. At `s = 1` it moves 2.5 m per step. Horizontal/up pan and forward/back dolly share this speed rule. `Camera.move` rotates the offset into root axes, inverse-rotates to anchor axes, updates the local pivot and releases active follow. It can retain the same moving anchor after release.
- **Rotation.** Control plus primary press captures canvas position and initial orientation. Until capture ends, drag computes rotation vector `(dy, dx, 0) × π/360` and post-multiplies the start quaternion by its exponential-map rotation. For an isolated 20-pixel horizontal drag that is 10° around camera Y. For a diagonal drag it is one rotation about a combined axis. With a fixed pivot this moves the eye around the pivot and keeps it centered. No explicit roll control, upright-lock, pitch clamp, or mouse recentering is present.
- **Zoom.** Each unconsumed wheel increment multiplies scale by `1.2^(-wheel)`, clamped to 10⁻¹²–1,000 px/unit. Positive wheel increases distance by 20% for one unit. The pivot stays fixed; scroll does not select the point under the cursor.
- **Following.** `Camera.follow` takes a registered `SceneObject`, uses its ID as anchor and its local center of mass as pivot. Space toggles tracking, Tab and Backspace cycle retained visuals in registry order. Following centers the target while orientation stays root-oriented; a rotating target can spin in view. Plain click inspects an entity separately. A successful workshop edit can follow and zoom automatically, and inspecting a craft does not generally make it the camera anchor.
- **Choosing a frame.** Workshop `chooseFrame` sets an anchor and pivot at frame origin or the assigned orbit site and scale 72. `beginMove` then focuses the original local position. These calls preserve the camera orientation. Training auto-follow uses scale 12 when the assigned structure is present.
- **Lost anchor.** `Camera.beforePublication` caches the pivot transformed into its old anchor's parent. `copyLocalFocus` releases follow if it loses the target and uses that fallback when the anchor is missing. If no fallback frame remains it resets to the root origin. The fallback is conditional on call order. When movement calls `anchor()` and writes its root result before `copyLocalFocus`, it can bypass the missing-anchor fallback. A whole-world clear/load also uses the replica lifecycle. Exact continuity under simultaneous target removal and input has not been checked in a live session.

The state is owned by the client thread. Replica frames and camera state are read by the render callback on the same EDT. Camera movement is immediate to the next paint even during paused simulation. Snapshot arrivals alter what the camera follows or how an anchor maps to the rotating universe. Movement, preview and selection use different coordinate conventions. Arrow keys translate in camera axes, while preview keys translate along the selected frame's axes.

## Comparing camera behaviors

| Behavior | Typical policy | Relationship to current camera |
| --- | --- | --- |
| First-person | Eye at avatar or vehicle seat, player controls orientation, no orbit distance | Requires a view/attachment policy with an eye pose. Existing positive offset models a pivot view and no character exists. |
| Third-person or vehicle follow | Offset from a target, possibly smoothing, look-ahead, collision avoidance and upright policy | Current target and frame association support centering. Current orientation does not adopt a target's axes and neither smoothing nor obstruction correction is present. |
| Free-flight | Translate and rotate eye independently with local or world-up constraints | Current movement is camera-axis translation of the pivot, and rotation pivots around a point in front. This can feel similar at some distances and very different at others. |
| Orbit | Rotate about a known target and adjust radius; often separate pan | Current drag and scale form a minimal orbit behavior. Cycling and following choose pivot identity independently of inspection. |
| Editor and construction | Pan, orbit and zoom over a work surface, potentially align to axes, frame selection, use ortho modes | Local frame math can support these policies. Current workshop commands set frame and focus directly and use a perspective view with fixed pixel focal length. |

The state/controller split is real but partial. The camera class knows the registry and fallback hierarchy, and multiple callers make decisions about when to move or zoom. Changing keyboard mappings or drag sensitivity is shallow. Moving to independent mode controllers would also require deciding who can change the pivot, anchoring, lens and automatic follow when the workshop acts. Potential usability issues include large changes in speed over zoom levels, rotating work axes against root-oriented view, and camera jumps at edit acknowledgement. Source establishes those behaviors. Preferred traversal speed, default mode and sensitivity require human use.
