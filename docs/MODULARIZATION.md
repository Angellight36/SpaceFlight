# SpaceFlight modularization

## Module boundaries

The build uses four coarse Gradle projects. Physics, geometry, mathematics,
serialization, networking and snapshots remain packages in `shared` because
they define the common simulation and wire-facing model used by both endpoints.

```mermaid
flowchart TD
    App[App / root launcher] --> Client
    App --> Server
    App --> Shared
    Client --> Shared
    Server --> Shared
    App --> Engine[Angellight Engine]
    Client --> Engine
    Server --> Engine
    Shared --> Engine
```

| Project | Source ownership |
| --- | --- |
| `app` (root project) | Desktop composition root, local save orchestration and save UI |
| `client` | Client loop, TCP viewer, camera, inspection, rendering and interactive UI |
| `server` | Authoritative server loop, connection handling and headless runner |
| `shared` | Game state, world generation, physics, geometry, math, navigation, orbit calculations, packet definitions, transports, serialization and snapshots |

The dependency graph is acyclic. `client` and `server` cannot compile against
one another. `Main` now lives in App, and `LocalSaves` plus `SaveLoadPanel` are
desktop composition code there. Server exposes the queued local save/load
operations required by that composition root; its operation queue and command
types remain private to the server loop.

The desktop distribution still packages the App launcher with its Client,
Server and Shared runtime jars. The remote viewer entry point remains
`client.ClientMain`; the dedicated and headless entry points remain in Server.

## Internal dependencies

The current coarse boundaries do not require splitting the common model. A few
package-level cycles remain inside `shared`, including physics and snapshot
types referencing each other, and domain objects participating in serialization
codecs. They do not cross the Client/Server boundary and are not project cycles.
Splitting those packages would require a concrete ownership decision about
snapshot capture and serialized domain reconstruction, so they remain together.

## Java module system status

The Gradle projects enforce compile-time dependency direction, but Java Platform
Module System descriptors are not yet added. All four projects use the local
Angellight Engine artifact. That jar has neither `module-info.class` nor a
manifest `Automatic-Module-Name`; Java cannot infer a valid module name from its
versioned filename because the inferred name contains segments beginning with
digits. `jar --describe-module` fails with `Invalid module name`. Each project
marks this as `TODO [MODULARIZATION]` at its Engine dependency. Give the Engine
artifact a stable module name before adding `module-info.java`; do not encode its
current version-derived filename into permanent `requires` directives.

Until that Engine change is made, SpaceFlight is modularized as Gradle projects,
not as JPMS named modules. Package-level cycles within `shared` are separately
deferred and do not prevent the Client/Server boundary.
