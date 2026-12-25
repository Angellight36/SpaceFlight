# Serialization and deserialization

The custom format is human-readable named sections and scalar values. Serialization
uses the existing `SerializationBuffer` and a reusable bidirectional codec for each
stored type; parsing stays independent of SpaceFlight classes. There is no reflection,
serialized class name, type discovery, dynamic loading, executable metadata, external
serialization library or native Java serialization.

## Construction worlds

The versioned `Construction` section holds component identities, shape and
mass definitions, local poses and motion, enrollment flags, and explicit point
connections. Thruster input bindings persist. Session permissions and live
throttle are reconstructed by the server after load. Celestial-only 3D saves
without that section remain readable.

The load restores celestial identities first, then adds construction frames
once each parent is available. It registers the saved point constraints after
all endpoints and enrollment are present. Duplicate identities, unknown parents,
cycles, inconsistent anchors and unsupported section versions reject the load.
Native Jolt state is rebuilt from the domain state on the first physics step.

## Using the APIs

```java
SerializationBuffer buffer = new SerializationBuffer();
buffer.put("GameState", state);
String text = buffer.toString();

DataNode parsed = SerializationParser.parse(text);
SerializationRegistry codecs = GameSerialization.createRegistry();
GameState restored = codecs.bind(parsed).get("GameState").asObject(GameState.class);
```

`GameSerialization.createRegistry()` explicitly registers all built-in codecs.
Its registration list is ordinary source code and callers can explicitly register
other types. A registry does not discover classes. `bind` creates a **new identity
context per load**; nested `data.get("Position").asObject(Vec3.class)` calls use
that same registry and context. Alternatively, `codecs.deserialize(GameState.class,
parsed.get("GameState"))` starts a fresh load from an unbound node. Do not reuse a
bound load context to load the same graph twice: duplicate IDs are rejected. Use
`bind` again for an independent copy.

Persistent values implement `Storable<T>`, which inherits `getCodec()` from
`CodecBacked<T>`. `SerializationBuffer.put` uses the supplied object's codec.
Its generic overload accepts `T extends CodecBacked<T>`. The indexed-collection
overload accepts `Iterable<T>` for that same supported type.
Nested objects and collections recursively use their codecs. Number, boolean, char,
enum, string, nested buffer and explicit `putNull` have separate overloads. There is
no `put(String, Object)` fallback or conversion of unsupported objects to strings.
`SerializationRegistry.register(Class<T>, SerializationCodec<T>)` enforces matching
types; its `getCodec` returns a wildcard for inspection and `deserialize` checks the
result against the requested class. Missing or duplicate registrations are errors.

The parser ignores indentation and builds `DataNode` values or named children.
`get(name)` handles both scalar and nested fields. Typed readers check conversions;
strings decode `\\`, `\"`, `\n`, `\r` and `\t`. Doubles use Java's round-trippable
decimal form and reject nonfinite values. `entries()` checks `Size` and requires
exactly `Entry0` through `EntryN-1`; collection order comes from those names, not
map iteration. Duplicate fields, malformed braces, missing fields, invalid scalar
conversions and invalid collection sizes fail with field/line information.

## State format and references

### Application packets

`PacketSerializer.serialize` and `PacketSerializer.deserialize` use an envelope
with a `Type` enum tag and a `Payload` section. The tag selects an explicitly
registered codec for ship intent, time acceleration, player assignment, or a
world snapshot. Packet envelopes are independent of the save format.

Player assignment carries the persistent IDs of the player and their craft.
World snapshots carry one shared context and the ordered entity snapshots for
that publication. Ship and celestial snapshots use their persistent entity
IDs. Bare physical bodies use their own IDs. Optional orbital and reference
values are explicitly nullable, and unknown component types are rejected.
Packet payloads contain immutable observations and can be encoded without a
connection or transport.

### Save files

The desktop launcher supplies `~/SpaceFlight/saves` by default. Set the JVM
property `spaceflight.saveDirectory` to override it. `SaveStorage` accepts a
directory as a `Path`, exposes its absolute path through `getSaveDirectory()`,
and creates missing directories on the first save.

```java
SaveStorage saves = new SaveStorage(Path.of("playtest", "saves"));
saves.saveNew("flight-1.save", state);
List<String> filenames = saves.listSaves();
GameState restored = saves.load("flight-1.save");
```

Each name is a single filename, including any optional extension. Start it
with an ASCII letter or digit and use only ASCII letters, digits, spaces,
periods, underscores, or hyphens. Trailing spaces and periods and reserved
Windows device names are rejected. Listing sorts regular files by name and
excludes symbolic links and temporary writes. It does not parse each file.

Call `saveNew()` or `save()` while the caller has exclusive access to the
state, such as between simulation ticks. Both write UTF-8 to a temporary
sibling file before moving it into place. `saveNew()` refuses an existing
destination. `save()` atomically replaces an existing save and reports an
I/O error if the filesystem cannot perform that move. Loading returns an
independent state for the caller to validate or queue for replacement.

### GameState fields

GameState includes its object `ID`, an `Identification` section, environment,
simulation seconds, physics registry, universe, spacecraft and player associations.
The `IDGenerator` codec owns the nested section and its saved `NextID` watermark:

```
GameState{
    ID:0
    Identification{
        NextID:13
    }
    ...
}
```

The physics registry has its own ID, a `Bodies` definition collection and a
`Members` collection of body IDs. Definitions include registered bare bodies and entity-owned bodies,
even when an entity's body is currently absent from the physics registry. `Members`
preserves the registry's iteration order for gravity and contact calculations.

Celestial bodies and spacecraft store a `PhysicalBodyID` rather than embedding a
second body definition. The universe names its physics registry ID and owns its
celestial body entries directly; each celestial body names its owning universe.
Spacecraft name the same registry ID; players store their own ID, state-local
control key and spacecraft ID. A body definition includes mass, optional collider,
exact heading coefficients, position, velocity, acceleration, accumulated force,
moment of inertia, angular velocity/acceleration and accumulated torque. `Collider:null`
represents an absent collider; a non-null collider retains radius and friction.

The GameState codec first reconstructs the generator and installs it as a service in
the load context. It then reconstructs the registry and all physical definitions,
followed by the universe, spacecraft and players. This explicit dependency order is
based on named fields, not their order in the text or the order of body definitions.
The per-load identity table verifies unique IDs, reference types and single entity
ownership. It restores registry membership separately from entity ownership and
does not call spawning methods that could add unintended bodies. Entities retain
the actual reconstructed component instances. Visual views are rebuilt from those
components; the simulation can resume without the original desktop objects.

The current GameState format requires `Identification` containing `NextID`.
Earlier saves with `NextID` directly under `GameState` do not load automatically;
they can be updated by moving that scalar into an `Identification` section without
changing its value. Still older preview output lacked other required state and cannot
be resumed by this simple change. There is no automatic migration. The underlying
human-readable section/scalar notation remains the same.

## ID and lifecycle boundaries

Restoration constructors are private to the corresponding nested codecs. The
`IDGenerator` implements `Storable<IDGenerator>`, so it can also be serialized and
reconstructed independently through its registered codec. Each GameState load uses
that codec to create a fresh generator with the saved `NextID` watermark. Runtime
ownership is not serialized: the restored generator starts unclaimed and becomes
owned when the GameState is reconstructed. All reconstructed objects share that
generator and retain their saved IDs without issuing replacements. Every restored ID
must be nonnegative and below the watermark; invalid watermarks or IDs are rejected. Objects created after restoration
start at the saved watermark, including when earlier issued objects are absent from
the save.

Restoring the same save twice creates independent graphs with matching logical IDs,
separate generators and separate per-load reference tables. Loading or failing to
load a graph does not change any existing state's allocator. Do not mix objects from
different graphs in one state: low-level registries remain directly mutable, and the
state serializer rejects physical bodies from another generator.

Save at a completed simulation boundary on the owning thread. Commands, camera,
local control selection, client render registries, snapshot identity labels, force-sample
history and diagnostic caches are client/transient data and are not restored.
Attach a new client after loading if those views are needed. Client-generated
renderables and customized colors are presentation data and are not preserved.
Current built-in classes are supported. A custom `PhysicalBody`, `SpaceShip`,
`CelestialBody`, `Universe` or `PhysicsRegistry` subclass may carry
additional behavior or state; the built-in codec rejects it rather than silently
loading it as a base type. Supporting it requires an explicitly designed/registered
codec and a format path for that type; this implementation does not dynamically
discover or instantiate arbitrary subtypes.

Desktop saves use the same human-readable format as the codec API.
Packet decoding limits section nesting to 32 levels. The TCP transport also
enforces a payload byte limit. Save loading uses the existing unrestricted
document parser.

## Verification

```powershell
.\gradlew.bat test assemble benchmarkClasses -Pheadless=false --rerun-tasks --console=plain
```

The tests exercise explicit and missing codec registration, nested vector and
collider reconstruction, indexed/empty collections, escaped strings and numeric
precision, duplicate/malformed data, standalone generator codecs, ID watermarks,
shared references, nullable
colliders, bare and unregistered physical bodies, multiple players, reversed
definition order and restored registry iteration order. All three startup environments
round-trip and continue with identical commands; their physical state and serialized
state are compared after repeated simulation updates. A fresh JVM restores a saved
allocator watermark and resumes without allocating replacement IDs. A compiler check
confirms that supported objects/collections compile and an arbitrary object does not.
The desktop-enabled suite also
checks existing camera, inspection, HUD and force-diagnostic behavior.
