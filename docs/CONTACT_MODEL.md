# Jolt contact and connection model

SpaceFlight owns component definitions, collision registration, identities, geometry, mass properties and point connection records. Jolt owns rigid-body motion, collision response and constraint solving. The physics space partitions nearby and connected components into local native worlds. Bodies are exported back to their immediate reference frames.

## Contacts and placement

Collision registration selects the native collision layer. The generated celestial bodies are registered as kinematic proxies when a local construction world is close enough. Registered components remain eligible for contacts when physically connected.

Spheres, boxes, convex hulls and compounds map to the corresponding Jolt shapes. SpaceFlight supplies the center of mass and full inertia tensor. For placement, a bounding-radius test rejects distant candidates before a Jolt shape-overlap query uses a local relative pose. Contact is allowed. Penetration beyond the sandbox placement allowance is rejected.

## Connections and topology

Each point has its own identity and two component-local anchors. One independent point maps to a Jolt point constraint, two distinct points map to a hinge, and three noncollinear points map to a fixed constraint. Redundant points remain in the authority data. The native joint is retained when the chosen constraint basis remains the same.

Connections never change reference-frame parenting or control permissions. Removing a connection recomputes local native membership without applying a gameplay impulse. Bodies and joints are recreated only when native membership or their definitions require it. World positions and joint pivots use Jolt's double-position path. Velocities, shapes and discrete solver steps use the native float path.
