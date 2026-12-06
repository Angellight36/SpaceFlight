# Persistent object identification

`Identification.getID()` is an immutable object identity issued once during
construction by the owning `GameState`'s `IDGenerator`, available as
`state.identification`. All identified objects in that state use the same sequence;
there are no class-local or registry-local persistent counters. Separate states
have independent sequences and can issue the same numeric IDs. IDs begin at zero,
are never recycled within a state, and do not change when an object is registered,
mutated, observed or passed to another consumer. Constructors and factories take
the generator directly so they can create objects without depending on GameState.

## Identified objects

| Type | Reason for an independent object ID |
| --- | --- |
| `GameState` | Authoritative root, clock and player/craft membership for one state instance. |
| `Universe` | Referenced world container owning star-system membership; adopting it in a state retains its identity. |
| `StarSystem` | Owns body membership and is referenced back by its celestial bodies. |
| `CelestialBody` | Celestial entity with classification, geometry, system ownership and a physical component. |
| `SpaceShip` | Spacecraft entity referenced by player associations and state membership. |
| `PhysicalBody` | Independently referenced by entities, the physical registry, orbital groupings and reference frames. |
| `PhysicsRegistry` | Shared registration container referenced by the state, systems and spacecraft; those references must resolve to one registry instance. |
| `GameState.Player` | Independent logical player association retained by state and the local client adapter. |

An entity and its physical component have **different IDs** because they are
different objects. Multiple references to the same component return the same ID;
registration does not copy it or assign another one. Physical-body subclasses
inherit one immutable ID, including implementations with custom gravitational mass.

Player `id()` remains the existing positive, state-local **control key**, used by
`GameState.getPlayer(...)` and intent maps. Player `getID()` is its persistent
object ID from the state's allocator. Both the control key and the object ID can
match values in another independent state. Players are added through
`GameState.addPlayer(...)`; their `id()` and `spacecraft()` accessors identify the
control key and the associated ship. Player objects use identity semantics.

Inspection and world snapshots use the spacecraft or celestial body's persistent
ID as the `EntityIdentity`. A physical body with no entity owner uses its own
persistent ID. Snapshot creation does not allocate IDs. Independent worlds can
still have overlapping numeric IDs.

## Deliberate exclusions

- `CircleCollider`: owned physical configuration, currently neither independently
  registered nor referenced by another authoritative entity. Its data belongs
  with the owning body; no separate persistent identity is needed.
- `OrbitalSystem`: currently a temporary aggregate view used for initialization,
  with no independent body or retained world membership.
- `ReferenceFrame` and captured frame state: live coordinate views or frozen
  calculations reconstructed from their referenced body.
- `Vec2`, `Angle2D`, intents, orbital elements, snapshots and diagnostic records:
  mathematical values, commands or observations, including immutable records
  allocated frequently during ordinary updates.
- Engine `Registry` collections: implementation containers owned by identified
  state/world/physics objects. Their members already have object IDs.
- Solvers, `GameSimulation`, `GameLoop`, factories/generators, rendering/camera
  objects and caches: runtime services, builders or client presentation, not
  independently persistent world objects.
- `SerializationBuffer`: a temporary output builder. Serialization preview work
  does not require identifying the buffer itself. Its implementation is unchanged.
- Enums: fixed definitions/classification values rather than newly created entities.

## Allocation diagnostic

```java
long issuedBefore = state.identification.getCurrentCount();
long objectID = body.getID();
long issuedAfter = state.identification.getCurrentCount();
```

Reading an ID or the diagnostic getter allocates nothing. Allocation and count
access on each generator are synchronized, so simultaneous construction using the
same generator receives unique IDs. Exhaustion throws rather than wrapping and
reusing IDs.

The count measures **issued IDs**, not currently live objects. It includes
unregistered/discarded objects and IDs consumed by construction attempts that
later fail. Ordinary constructors allocate once even through delegating constructors;
restoration constructors reserve the saved ID instead of issuing a replacement.
Factories consume no IDs until they actually construct identified objects.

Current fresh startup deltas are:

| Environment | IDs issued |
| --- | ---: |
| Empty Space | 6 |
| Single Planet | 9 |
| Solar System | 13 |

Normal physics, pause, snapshot publication, inspection, diagnostics and rendering
issue no additional IDs when they create no persistent objects. These counts make
unexpected domain-object construction visible without counting temporary vectors
or snapshot allocations.

Each state owns one generator, and the same generator must be supplied when
constructing its universe, physics registry, systems, bodies and spacecraft.
A generator cannot be claimed by two GameStates. Its codec stores the `NextID`
watermark in a nested `Identification` section. Loading creates a fresh generator
with that watermark and restores IDs without issuing replacements; the same codec
also supports independent generator serialization.
A negative watermark or an ID at or above the watermark is rejected. Separate loads
have separate generators and identity tables, even when their IDs match. A failed
load cannot advance another state's counter. The low-level Engine registries remain
mutable; callers must not insert objects from another state's sequence. The GameState
serializer rejects mixed-generator physical bodies rather than writing an ambiguous
graph. There is no networking or lifecycle system. See
[serialization](SERIALIZATION.md) for the format and restoration boundary.

## Verification

```powershell
.\gradlew.bat test assemble -Pheadless=false --console=plain
```

`IdentificationTest` checks uniqueness across all eight types within a world and
independence between worlds, constructor paths, shared references, registration idempotence, mutation/lifetime
stability, temporary-object exclusions and concurrent construction. It also advances
all four startup environments through standalone physics and the desktop adapter, including
pause, force diagnostics and actual image rendering, while asserting an unchanged
allocation count. The existing regression suite continues to compare physical
results and snapshots against the original simulation pipeline.
