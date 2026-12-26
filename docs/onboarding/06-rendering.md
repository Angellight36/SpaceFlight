# 6. From geometry to a displayed frame

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: camera](05-camera.md) · [Next: interaction](07-interaction.md)

The renderer answers a specific question. Given a set of immutable observations, a camera and a viewport, which object contributes which color at each pixel? SpaceFlight answers this on the CPU and hands the finished image to Java2D. There is no graphics-device scene or shader program in this path.

## Geometry and the representations it serves

A **vertex** is a point with optional attributes. **Edges** join vertices. A **face** is a surface polygon, and triangulation divides it into triangles. A **mesh** is a collection of vertices and faces. An **index buffer** stores vertex numbers for faces so triangles can reuse transformed vertices. **Winding** is the order of the three corners, which determines the sign of the face normal from a cross product. A **surface normal** describes a perpendicular direction to the surface. Normals can be computed once per face for flat shading or provided per vertex and interpolated for smooth shading. A **material** defines how a surface responds to light or what shader and textures to use. **UVs** map surface points to locations in a texture. A **bounding volume** such as a sphere is a cheap conservative spatial approximation.

| Purpose | Representation in SpaceFlight |
| --- | --- |
| Physical definition | `Geometry` values such as `Box`, `Sphere`, `ConvexHull`, and `CompoundGeometry`; local origin, center of mass and computed mass properties. |
| Collision | Collision registry and collider geometry. `JoltShapeFactory` converts geometry and handles origin/center conventions. An analytic sphere remains a shape even if its rendered triangles are coarse. |
| Render | `VisualSnapshot` carries geometry, center, ARGB color, foreground flag, and optional attachment and thruster observations. `TriangleMesh` builds packed doubles for positions and integer face indices. A box uses 8 vertices and 12 triangles. Spheres use 16 latitude and 32 longitude segments with 960 triangles. Compound children are transformed and appended; hulls have explicit faces. |
| Preview | The same mesh builder, using the would-be candidate's pose, drawn as wire edges in teal or red. No authoritative enrollment. |
| Selection | The solid scene or its tiny foreground markers writes per-pixel IDs and reciprocal depth. Mesh-based visible selection follows the rendered surface. The ID of a marker can still be selected, while marker depth cannot locate a physical surface point. |

Sharing the geometry value keeps visuals roughly aligned with the shape. It does not require collision tests to rasterize, or every collision location to be visible. A textured skin could have more detail than its collider, an invisible proxy could be simpler than a display surface, and a picking tolerance could intentionally make a thin part easier to select. Here the mesh has no UVs, authored normals, material hierarchy or textures. [Mesh builder](../../client/src/main/java/com/angellight/spacegame/client/render/TriangleMesh.java), [scene object](../../client/src/main/java/com/angellight/spacegame/client/render/SceneObject.java), [shape factory](../../shared/src/main/java/com/angellight/spacegame/physics/JoltShapeFactory.java).

## From a local vertex to a pixel

Vectors describe positions, offsets or directions. A matrix is a linear map and can express rotations and scales. Homogeneous coordinates append a fourth value so a 4×4 matrix can include translation: a point has $w=1$, a direction $w=0$. A unit quaternion is a compact rotation operator. Given a vector $v$, its rotation is equivalent to a 3×3 rotation matrix, or to quaternion multiplication $q(0,v)q^{-1}$ with the scalar written first in this mathematical expression. The Java fields store x, y, z, w.

In a conventional matrix pipeline:

```text
vertex in model space → model matrix → world space
  → view matrix (inverse camera pose) → camera space
  → projection matrix → homogeneous clip space
  → clip against view volume → divide XYZ by w → NDC
  → viewport scale and offset → screen coordinates
```

**Clip space** keeps the homogeneous coordinates, including depth and $w$, for tests against planes of the view volume. **Normalized device coordinates** (NDC) are unit viewport coordinates after division, normally with X/Y from -1 to +1. Depth conventions vary by API. With the positive-forward convention and focal length $f$ pixels, one can choose $w_c=z$ and clip-space $x_c=(2f/W)x$, $y_c=(2f/H)y$. Division gives NDC, and then Y is flipped when mapping to a top-left screen origin. This yields:

```text
screenX = W / 2 + f * x / z
screenY = H / 2 - f * y / z
f = H / (2 * tan(verticalFov / 2))
horizontalFov = 2 * atan((W / H) * tan(verticalFov / 2))
```

Doubling $z$ halves a lateral offset because rays converge at the eye. With a fixed field of view, increasing resolution scales $f$. The implementation fixes $f=600$ pixels, so viewport dimensions determine the field of view. Near clipping cuts geometry whose view Z is too small. Finite far clipping is common for visibility and depth precision with fixed-range depth buffers. SpaceFlight implements near-plane clipping and viewport bounds, with no finite far plane or explicit NDC stage.

### The reference-frame version

[`SceneFrames.resolve`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneFrames.java#L112) uses [`ReferenceFrameTransform.resolveSpatial`](../../shared/src/main/java/com/angellight/spacegame/physics/ReferenceFrameTransform.java#L15). Resolve the model relative to the camera anchor using the shared ancestor, before subtracting the local camera focus. Compute the rotation from anchor axes into camera axes from orientation and the anchor's root rotation. The renderer works directly with view coordinates and projects using the formulas above.

Worked example with a 90° Z rotation of a component relative to the anchor and with identity anchor-to-view rotation:

1. Local vertex `(1,0,0)` rotates to `(0,1,0)`. A component origin at `(3,1,0)` in the anchor puts that vertex at `(3,2,0)`. The code transforms the center of mass and the vertex's offset from it, which gives this same result.
2. The camera focuses on anchor point `(2,1,0)` at 10 m distance. Subtract focus to get `(1,1,0)`, then add distance to view Z to get `(1,1,10)`.
3. At 800×600 and focal length 600 px, project to `(460,240)` with reciprocal depth 0.1. NDC in the conventional formulation would be `(0.15,0.20)` before converting Y to screen coordinates.

If both object and camera are children of a carrier near $10^{16}$ m in a root axis, an IEEE-754 double in that magnitude range has spacing of about 2 m. Summing each meter-scale offset into a separate absolute coordinate first can discard the difference. Resolving through the carrier keeps local offsets, and using its orientation to map axes does not require using its large absolute translation. This protects differences that are expressible in the hierarchy. Precision lost earlier in an input or in a flattened snapshot cannot be recovered by subtracting later.

## How triangles become samples

Take projected corners A=(10,10), B=(14,10), C=(10,14). For pixel center (11.5,11.5), the signed triangle edge tests give barycentric weights (0.25, 0.375, 0.375). An **edge function** is a signed 2D cross product that measures which side of a directed edge receives a sample. Dividing the values from the three opposite edges by triangle oriented area gives the weights. Positive weights summing to one indicate coverage. SpaceFlight checks pixel centers inside the triangle's clamped screen bounding box. It discards near-zero or nonfinite projected area, and accepts either orientation. There is no multisample antialiasing or backface culling in this path.

If A, B and C have depths of 2, 4 and 4 m, the interpolated reciprocal depth is `0.25/2 + 0.375/4 + 0.375/4 = 0.3125`, so the view depth is 3.2 m. Linear interpolation of physical Z would give 3.5 m and would be wrong under perspective projection. For a general vertex attribute such as a UV, perspective-correct interpolation interpolates attribute divided by Z and divides the result by interpolated 1/Z. Current triangles have constant shaded color, so the pixel loop only interpolates depth. A larger reciprocal depth wins. Color, reciprocal depth and entity ID update together. Equal depth preserves the earlier winner because the comparison is strict.

The near-plane clipper intersects polygon edges with the plane, keeps visible vertices, and fans a three- or four-vertex result into triangles. For example, an edge from Z=0 to Z=2 crosses a Z=1 plane halfway along its endpoints. Bounding-box clamping prevents offscreen samples from entering the framebuffer. Axis, force and preview lines use near and screen segment clipping and a tolerant depth comparison, updating only color. The tiny foreground object markers belong to the solid pass and write IDs.

The inner part of the pixel loop writes all three solid-scene buffers together:

```java
double z = u * izer[a] + v * izer[b] + w * izer[c];
int index = y * width + x;
if (z > depth[index]) { depth[index] = z; pixels[index] = color; ids[index] = id; }
```

`z` in that loop is reciprocal depth. The X/Y reconstruction later uses its inverse and the same focal length. [`SceneRenderer.raster`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneRenderer.java#L223).

## Lighting as presentation

Ambient light gives a base brightness. Diffuse light depends on the angle between the light vector and surface normal. A directional light uses the same direction everywhere. A point light has a position, varying direction and potentially attenuation. Specular lighting models highlights based on view and light directions. Shadows require a visibility test from the light's perspective or another occlusion approximation. Smooth shading interpolates normals or lighting, while flat shading computes one value per face.

`SceneRenderer.triangle` computes a cross product in view space and shades the whole face with `0.27 + 0.73 * abs(dot(unitNormal,(-0.35,0.55,-0.76)))`, capped at 1. It multiplies RGB values by that factor. The absolute value lights both windings. This is a camera-fixed visual cue, so orbiting changes brightness without a star moving. It has no transported light, cast shadows, specular term, or textured materials. Celestial colors are presentation choices. A future physical model of emitted radiation or photons would solve a different problem.

## Actual frame in execution order

1. `ClientLoop.receivePublications` coalesces newer full packets and applies a publication using `SnapshotPresentation.apply`. `SceneFrames.apply` keeps frame nodes and mutates poses while topology is stable; it rebuilds links when membership or parents change. `SnapshotPresentation` retains `SceneObject` by ID, and `SceneObject.update` rebuilds its mesh only when geometry equality changes. Deletion unregisters the visual when the ID disappears from the publication.
2. `SwingWorldHost.tick` requests repaint. `WorldView.paintComponent` asks the game for a frame. `Frame.getFrame` prepares UI and returns its retained self. Engine `WorldRenderer.renderFrame` clears and calls the game with transformed 2D graphics, then calls its screen overlay with screen-axis graphics.
3. The transformed-game pass is empty in this `Frame`. `drawOverlay` invokes `SceneRenderer.render`. It resizes the image and companion arrays on dimension changes and clears color, depth and IDs each paint. It resolves camera and object poses and does a coarse near bound check. Tiny foreground objects with projected radius under two pixels use a depth-tested marker. Other visible candidates go through mesh transform, near clip, flat lighting, projected bounds and raster loops. The renderer scans the retained list, with no general spatial/frustum index.
4. It draws selected/debug axes, connection marks, force and emitter lines, and the placement wireframe in the same image. `SceneObject` caches raster pose for later surface reconstruction. The ghost stores local geometry and pose in the renderer across paints, though clearing it drops its current geometry key.
5. `SceneRenderer.draw` blits the buffered image. `UIRegistry.drawScreen` draws regular UI then screen overlays with Java2D. Swing presents the completed paint. `UIRegistry` also defines legacy world and annotation hooks; current `Frame` does not invoke them. The Engine delivers a surface and paint contract. The depth and ID arrays, projected scene and UI order belong to SpaceFlight.

```mermaid
flowchart LR
    S[World snapshot] --> R[Retained objects and replica frames]
    R --> T[Anchor relative camera transforms]
    T --> N[Near clip and perspective projection]
    N --> K[Edge tests and reciprocal depth]
    K --> B[Color and depth and IDs]
    B --> D[Debug and ghost lines]
    D --> U[Image blit and screen UI]
    U --> W[Swing paint]
    B --> P[Next input step can pick]
```

## Cost and the GPU boundary

Fixed-size frame work includes clearing buffers. The scene adds frame traversal and transformations proportional to visible candidate vertices, triangle setup proportional to submitted faces, and pixel coverage work proportional to scanned bounding boxes. **Overdraw** means multiple triangles visit the same sample even when only the nearest is visible. More resolution increases buffer traffic and often sample work. At 1280×720 the image (4 bytes), reciprocal depth (8) and view IDs (8) total about 17.6 MiB excluding Java objects and Swing buffers. The renderer reuses those arrays and grows a transformed-vertex scratch array on demand. Publication performs separate object/list work, mesh builds allocate on geometry changes, UI can make graphics copies, and the Java2D blit has its own cost.

Historical Sprint 5 retained scene tests with debug drawing measured **0.595 ms** for 100 objects at 800×450 and **2.551 ms** at 1280×720. An alternate 1,000-object preview fixture at 1280×720 took about **3.52 ms** and reported roughly **58 KB Java allocation per frame**. These fixtures omit Swing blit and transport and do not measure game frame pacing under simultaneous local server work. Scene coverage and triangles matter more than object count alone. [Benchmark methods and records](../SPRINT_5_INTERACTIVE_CONSTRUCTION.md#cpu-rasterizer-and-preview).

A **graphics API** submits commands and resources to a device. A **context** or equivalent device/session owns them and establishes which thread and window/surface may use them. **Vertex buffers** hold positions/attributes, **index buffers** express triangles, and a **vertex shader** maps vertices into clip space. Hardware rasterizes those triangles. A **fragment shader** computes sample outputs from interpolated values, **uniforms** provide frame or draw parameters, and **textures** store sampled data. Draw calls submit meshes; **instancing** applies the same mesh to multiple object transforms in one submission. A **render pass** writes specified color/depth or auxiliary targets, such as an integer ID attachment, under a consistent state. Presentation submits a completed swap surface to the compositor.

In a GPU version, the CPU can still apply snapshots, resolve shared-ancestor transforms in doubles and submit camera-relative object transforms with small translations. The device can consume float-local vertices, transform, clip, rasterize, shade, depth-test and present. Passing two huge float universe positions to the device before subtraction would lose the precision that the current client preserves. Mesh topology, replica frames, scene identity, camera state, colors, and preview intent can survive. The mutable CPU pixel/depth/ID buffers, current paint contract and `SceneObject`'s per-paint picking glue need attention. A GPU ID pass/readback could keep pixel-based selection, while ray queries could support picking independently of device readback.

A low-level graphics API exposes drawing and synchronization; a rendering library supplies helpers for surfaces or resources; a rendering engine owns scene processing and passes; a complete game engine may also host other subsystems. Nothing in this evaluation picks which layer should implement a future SpaceFlight renderer. The useful comparison is ownership, precision, selection behavior, and measured pacing on the intended hardware. [Decision questions](13-boundaries.md#owner-decisions).
