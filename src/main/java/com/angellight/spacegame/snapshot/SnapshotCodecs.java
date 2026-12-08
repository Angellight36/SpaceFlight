package com.angellight.spacegame.snapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.physics.MaterialFailure;

import com.angellight.spacegame.orbit.OrbitPrediction;
import com.angellight.spacegame.orbit.OrbitType;
import com.angellight.spacegame.orbit.OrbitalElements;
import com.angellight.spacegame.orbit.TrajectoryClass;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.SerializationRegistry;
import com.angellight.spacegame.world.CelestialBody;

/** Explicit codecs for complete immutable entity observations and their built-in components. */
public final class SnapshotCodecs {
    private static final SerializationCodec<SnapshotVector> VECTOR = new SnapshotVectorCodec();
    /** Codec for the shared context stored once per publication. */
    public static final SerializationCodec<SnapshotContext> CONTEXT = new SnapshotContextCodec();
    private static final SerializationCodec<EntityIdentity> IDENTITY = new EntityIdentityCodec();
    private static final SerializationCodec<PhysicsSnapshot> PHYSICS = new PhysicsSnapshotCodec();
    private static final SerializationCodec<ShipSnapshot> SHIP = new ShipSnapshotCodec();
    private static final SerializationCodec<StructuralSnapshot> STRUCTURAL = new StructuralSnapshotCodec();
    private static final SerializationCodec<CelestialSnapshot> CELESTIAL = new CelestialSnapshotCodec();
    private static final SerializationCodec<ForceSampleSnapshot> FORCE = new ForceSampleSnapshotCodec();
    private static final SerializationCodec<CollisionSnapshot> COLLISION = new CollisionSnapshotCodec();
    private static final SerializationCodec<VisualSnapshot> VISUAL = new VisualCodec();
    private static final SerializationCodec<ColliderGeometrySnapshot> COLLIDER_GEOMETRY = new ColliderGeometryCodec();
    private static final SerializationCodec<BodyReference> REFERENCE = new BodyReferenceCodec();
    private static final SerializationCodec<OrbitSnapshot> ORBIT = new OrbitSnapshotCodec();
    private static final SerializationCodec<OrbitPrediction> PREDICTION = new OrbitPredictionCodec();
    private static final SerializationCodec<OrbitalElements> ELEMENTS = new OrbitalElementsCodec();
    private static final SerializationCodec<InspectionSnapshot> INSPECTION = new InspectionSnapshotCodec();

    private SnapshotCodecs() { }

    /** Registers the nested value codecs used to reconstruct a snapshot. */
    public static void register(SerializationRegistry registry) {
        registry.register(Geometry.class, GeometryCodec.INSTANCE);
        registry.register(SnapshotVector.class, VECTOR);
        registry.register(SnapshotContext.class, CONTEXT);
        registry.register(EntityIdentity.class, IDENTITY);
        registry.register(PhysicsSnapshot.class, PHYSICS);
        registry.register(ShipSnapshot.class, SHIP);
        registry.register(StructuralSnapshot.class, STRUCTURAL);
        registry.register(CelestialSnapshot.class, CELESTIAL);
        registry.register(ForceSampleSnapshot.class, FORCE);
        registry.register(CollisionSnapshot.class, COLLISION);
        registry.register(VisualSnapshot.class, VISUAL);
        registry.register(ColliderGeometrySnapshot.class, COLLIDER_GEOMETRY);
        registry.register(BodyReference.class, REFERENCE);
        registry.register(OrbitSnapshot.class, ORBIT);
        registry.register(OrbitPrediction.class, PREDICTION);
        registry.register(OrbitalElements.class, ELEMENTS);
        registry.register(InspectionSnapshot.class, INSPECTION);
    }

    /** Serializes one entity within a publication whose shared context is stored by the caller. */
    public static SerializationBuffer serializeEntity(EntitySnapshot entity) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("Identity", IDENTITY.serialize(entity.identity()));
        SerializationBuffer components = new SerializationBuffer();
        components.put("Physics", PHYSICS.serialize(entity.physics()));
        putComponent(components, "Ship", entity.component(ShipSnapshot.class), SHIP);
        putComponent(components, "Structural", entity.component(StructuralSnapshot.class), STRUCTURAL);
        putComponent(components, "Celestial", entity.component(CelestialSnapshot.class), CELESTIAL);
        putComponent(components, "ForceSample", entity.component(ForceSampleSnapshot.class), FORCE);
        putComponent(components, "Collision", entity.component(CollisionSnapshot.class), COLLISION);
        putComponent(components, "Visual", entity.component(VisualSnapshot.class), VISUAL);
        putComponent(components, "ColliderGeometry", entity.component(ColliderGeometrySnapshot.class), COLLIDER_GEOMETRY);
        putComponent(components, "Inspection", entity.component(InspectionSnapshot.class), INSPECTION);
        for (Class<? extends SnapshotComponent> type : entity.components().keySet()) {
            if (type != PhysicsSnapshot.class && type != ShipSnapshot.class && type != StructuralSnapshot.class && type != CelestialSnapshot.class && type != ForceSampleSnapshot.class && type != InspectionSnapshot.class && type != CollisionSnapshot.class && type != VisualSnapshot.class && type != ColliderGeometrySnapshot.class) {
                throw new IllegalArgumentException("Unsupported snapshot component: " + type.getName());
            }
        }
        data.put("Components", components);
        SerializationBuffer orbits = new SerializationBuffer();
        for (int index = 0; index < entity.orbits().size(); index++) {
            orbits.put("Entry" + index, ORBIT.serialize(entity.orbits().get(index)));
        }
        orbits.put("Size", entity.orbits().size());
        data.put("Orbits", orbits);
        return data;
    }

    /** Reconstructs one entity and attaches the publication context shared by its peers. */
    public static EntitySnapshot deserializeEntity(DataNode data, SnapshotContext context) {
        Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>();
        for (var entry : data.get("Components").children().entrySet()) {
            Class<? extends SnapshotComponent> type = switch (entry.getKey()) {
                case "Physics" -> PhysicsSnapshot.class;
                case "Ship" -> ShipSnapshot.class;
                case "Structural" -> StructuralSnapshot.class;
                case "Celestial" -> CelestialSnapshot.class;
                case "ForceSample" -> ForceSampleSnapshot.class;
                case "Collision" -> CollisionSnapshot.class;
                case "Visual" -> VisualSnapshot.class;
                case "ColliderGeometry" -> ColliderGeometrySnapshot.class;
                case "Inspection" -> InspectionSnapshot.class;
                default -> throw new IllegalArgumentException("Unknown snapshot component: " + entry.getKey());
            };
            components.put(type, entry.getValue().asObject(type));
        }
        List<OrbitSnapshot> orbits = new ArrayList<>();
        for (DataNode orbit : data.get("Orbits").entries()) orbits.add(orbit.asObject(OrbitSnapshot.class));
        return new EntitySnapshot(data.get("Identity").asObject(EntityIdentity.class), context, components, orbits);
    }

    /** Writes a present component and omits absent optional components from the compact format. */
    private static <T> void putComponent(SerializationBuffer data, String name, Optional<T> value, SerializationCodec<T> codec) {
        if (value.isPresent()) {
            data.put(name, codec.serialize(value.orElseThrow()));
        }
    }

    /** Writes an optional object with an explicit null marker so round trips preserve absence. */
    private static <T> void putOptional(SerializationBuffer data, String name, Optional<T> value, SerializationCodec<T> codec) {
        if (value.isPresent()) {
            data.put(name, codec.serialize(value.orElseThrow()));
        }
        else {
            data.putNull(name);
        }
    }

    /** Decodes an explicitly nullable subsection using its registered codec. */
    private static <T> Optional<T> optional(DataNode node, Class<T> type) {
        return node.isNull() ? Optional.empty() : Optional.of(node.asObject(type));
    }

    /** Serializes an optional numeric value without inventing a sentinel number. */
    private static void putOptionalDouble(SerializationBuffer data, String name, OptionalDouble value) {
        if (value.isPresent()) {
            putNumber(data, name, value.getAsDouble());
        }
        else {
            data.putNull(name);
        }
    }

    /** Restores an optional number from its scalar or explicit null representation. */
    private static OptionalDouble optionalDouble(DataNode node) {
        return node.isNull() ? OptionalDouble.empty() : OptionalDouble.of(node.asDouble());
    }

    /** Rejects non-finite values before they enter the human-readable snapshot format. */
    private static void putNumber(SerializationBuffer data, String name, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        data.put(name, value);
    }

    /** Decodes a finite nonnegative scalar used for lengths, energies, or magnitudes. */
    private static double nonnegative(DataNode node) {
        double value = node.asDouble();
        if (value < 0) {
            throw new IllegalArgumentException("Snapshot value must be nonnegative: " + value);
        }
        return value;
    }

    /** Decodes a strictly positive scalar used for quantities that cannot be zero. */
    private static double positive(DataNode node) {
        double value = node.asDouble();
        if (value <= 0) {
            throw new IllegalArgumentException("Snapshot value must be positive: " + value);
        }
        return value;
    }

    /** Decodes optional simulation time whose unset representation is minus one. */
    private static double atLeastMinusOne(DataNode node) {
        double value = node.asDouble();
        if (!Double.isFinite(value) || value < -1) {
            throw new IllegalArgumentException("Snapshot time must be finite and at least -1: " + value);
        }
        return value;
    }

    private static double optionalNonnegative(DataNode data, String key, double defaultValue) {
        return data.children().containsKey(key) ? nonnegative(data.get(key)) : defaultValue;
    }

    private static double optionalAtLeastMinusOne(DataNode data, String key, double defaultValue) {
        return data.children().containsKey(key) ? atLeastMinusOne(data.get(key)) : defaultValue;
    }

    private static String optionalString(DataNode data, String key, String defaultValue) {
        return data.children().containsKey(key) ? data.get(key).asString() : defaultValue;
    }

    private static long optionalLong(DataNode data, String key, long defaultValue) {
        long value = data.children().containsKey(key) ? data.get(key).asLong() : defaultValue;
        if (value < -1) {
            throw new IllegalArgumentException("Snapshot event source body ID must be at least -1: " + value);
        }
        return value;
    }

    /** Decodes nonnegative persistent IDs and publication update numbers. */
    private static long nonnegativeLong(DataNode node) {
        long value = node.asLong();
        if (value < 0) {
            throw new IllegalArgumentException("Snapshot identity or update must be nonnegative: " + value);
        }
        return value;
    }

    /** Encodes a geometry point through the shared immutable vector codec. */
    private static SerializationBuffer point(Point point) {
        return VECTOR.serialize(new SnapshotVector(point.x(), point.y()));
    }

    /** Restores geometry coordinates from the same vector representation used by snapshots. */
    private static Point readPoint(DataNode data) {
        SnapshotVector vector = data.asObject(SnapshotVector.class);
        return new Point(vector.x(), vector.y());
    }

    private static final class ColliderGeometryCodec implements SerializationCodec<ColliderGeometrySnapshot> {
        @Override
        public SerializationBuffer serialize(ColliderGeometrySnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Shape", GeometryCodec.INSTANCE.serialize(value.geometry()));
            data.put("CenterOfMass", point(value.centerOfMass()));
            return data;
        }

        @Override
        public ColliderGeometrySnapshot deserialize(DataNode data) {
            return new ColliderGeometrySnapshot(data.get("Shape").asObject(Geometry.class), readPoint(data.get("CenterOfMass")));
        }
    }

    private static final class VisualCodec implements SerializationCodec<VisualSnapshot> {
        @Override
        public SerializationBuffer serialize(VisualSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Shape", GeometryCodec.INSTANCE.serialize(value.geometry()));
            data.put("CenterOfMass", point(value.centerOfMass()));
            data.put("ARGB", value.argb());
            data.put("MinimumPixels", value.minimumPixels());
            data.put("Foreground", value.foreground());
            SerializationBuffer emitters = new SerializationBuffer();
            int index = 0;
            for (VisualSnapshot.Emitter emitter : value.emitters()) {
                SerializationBuffer entry = new SerializationBuffer();
                entry.put("Mount", point(emitter.mount()));
                entry.put("Direction", point(emitter.direction()));
                entry.put("Throttle", emitter.throttle());
                emitters.put("Entry" + index++, entry);
            }
            emitters.put("Size", index);
            data.put("Emitters", emitters);
            return data;
        }

        @Override
        public VisualSnapshot deserialize(DataNode data) {
            List<VisualSnapshot.Emitter> emitters = new ArrayList<>();
            for (DataNode entry : data.get("Emitters").entries()) {
                emitters.add(new VisualSnapshot.Emitter(readPoint(entry.get("Mount")), readPoint(entry.get("Direction")), entry.get("Throttle").asDouble()));
            }
            long color = data.get("ARGB").asLong();
            if (color < Integer.MIN_VALUE || color > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("ARGB must be a signed 32-bit integer");
            }
            return new VisualSnapshot(data.get("Shape").asObject(Geometry.class), readPoint(data.get("CenterOfMass")), (int) color, data.get("MinimumPixels").asDouble(), data.get("Foreground").asBoolean(), emitters);
        }
    }

    /** Validates the finite multiplier embedded in snapshot publication context. */
    private static float timeAcceleration(DataNode node) {
        float value = (float) nonnegative(node);
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("Time acceleration exceeds float range");
        }
        return value;
    }

    private static final class SnapshotVectorCodec implements SerializationCodec<SnapshotVector> {
        @Override
        public SerializationBuffer serialize(SnapshotVector value) {
            SerializationBuffer data = new SerializationBuffer();
            putNumber(data, "X", value.x());
            putNumber(data, "Y", value.y());
            return data;
        }

        @Override
        public SnapshotVector deserialize(DataNode data) {
            return new SnapshotVector(data.get("X").asDouble(), data.get("Y").asDouble());
        }
    }

    private static final class SnapshotContextCodec implements SerializationCodec<SnapshotContext> {
        @Override
        public SerializationBuffer serialize(SnapshotContext value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Update", value.update());
            putNumber(data, "SimulationSeconds", value.simulationSeconds());
            putNumber(data, "TimeAcceleration", value.timeAcceleration());
            data.put("Environment", value.environment());
            data.put("NumericalFailurePaused", value.numericalFailurePaused());
            return data;
        }

        @Override
        public SnapshotContext deserialize(DataNode data) {
            DataNode fault = data.children().get("NumericalFailurePaused");
            return new SnapshotContext(nonnegativeLong(data.get("Update")), nonnegative(data.get("SimulationSeconds")), timeAcceleration(data.get("TimeAcceleration")), data.get("Environment").asString(), fault != null && fault.asBoolean());
        }
    }

    private static final class EntityIdentityCodec implements SerializationCodec<EntityIdentity> {
        @Override
        public SerializationBuffer serialize(EntityIdentity value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", value.id());
            data.put("Name", value.name());
            return data;
        }

        @Override
        public EntityIdentity deserialize(DataNode data) {
            return new EntityIdentity(nonnegativeLong(data.get("ID")), data.get("Name").asString());
        }
    }

    private static final class PhysicsSnapshotCodec implements SerializationCodec<PhysicsSnapshot> {
        @Override
        public SerializationBuffer serialize(PhysicsSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            putNumber(data, "Mass", value.mass());
            putNumber(data, "GravitationalMass", value.gravitationalMass());
            data.put("Position", VECTOR.serialize(value.position()));
            data.put("Velocity", VECTOR.serialize(value.velocity()));
            data.put("Acceleration", VECTOR.serialize(value.acceleration()));
            data.put("AppliedForce", VECTOR.serialize(value.appliedForce()));
            data.put("Momentum", VECTOR.serialize(value.momentum()));
            putNumber(data, "Heading", value.heading());
            putNumber(data, "AngularVelocity", value.angularVelocity());
            putNumber(data, "AngularAcceleration", value.angularAcceleration());
            putNumber(data, "Torque", value.torque());
            putNumber(data, "AngularMomentum", value.angularMomentum());
            putNumber(data, "MomentOfInertia", value.momentOfInertia());
            putOptionalDouble(data, "CollisionRadius", value.collisionRadius());
            return data;
        }

        @Override
        public PhysicsSnapshot deserialize(DataNode data) {
            return new PhysicsSnapshot(positive(data.get("Mass")), data.get("GravitationalMass").asDouble(), data.get("Position").asObject(SnapshotVector.class), data.get("Velocity").asObject(SnapshotVector.class), data.get("Acceleration").asObject(SnapshotVector.class), data.get("AppliedForce").asObject(SnapshotVector.class), data.get("Momentum").asObject(SnapshotVector.class), data.get("Heading").asDouble(), data.get("AngularVelocity").asDouble(), data.get("AngularAcceleration").asDouble(), data.get("Torque").asDouble(), data.get("AngularMomentum").asDouble(), positive(data.get("MomentOfInertia")), optionalDouble(data.get("CollisionRadius")));
        }
    }

    private static final class ShipSnapshotCodec implements SerializationCodec<ShipSnapshot> {
        @Override
        public SerializationBuffer serialize(ShipSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("AppliedThrust", VECTOR.serialize(value.appliedThrust()));
            data.put("Wreck", value.wreck());
            data.put("MaximumThrust", value.maximumThrust());
            data.put("MaximumTorque", value.maximumTorque());
            return data;
        }

        @Override
        public ShipSnapshot deserialize(DataNode data) {
            double maximumThrust = data.children().containsKey("MaximumThrust") ? nonnegative(data.get("MaximumThrust")) : 0;
            double maximumTorque = data.children().containsKey("MaximumTorque") ? nonnegative(data.get("MaximumTorque")) : 0;
            return new ShipSnapshot(data.get("AppliedThrust").asObject(SnapshotVector.class), data.children().containsKey("Wreck") && data.get("Wreck").asBoolean(), maximumThrust, maximumTorque);
        }
    }

    private static final class StructuralSnapshotCodec implements SerializationCodec<StructuralSnapshot> {
        @Override
        public SerializationBuffer serialize(StructuralSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            putNumber(data, "Integrity", value.integrity());
            putNumber(data, "MaximumIntegrity", value.maximumIntegrity());
            putNumber(data, "BaseYieldStrengthPascals", value.baseYieldStrengthPascals());
            putNumber(data, "EffectiveYieldStrengthPascals", value.effectiveYieldStrengthPascals());
            putNumber(data, "BaseUltimateStrengthPascals", value.baseUltimateStrengthPascals());
            putNumber(data, "EffectiveUltimateStrengthPascals", value.effectiveUltimateStrengthPascals());
            putNumber(data, "AccumulatedStressPascals", value.accumulatedStressPascals());
            putNumber(data, "StressCapacityPascals", value.stressCapacityPascals());
            putNumber(data, "CurrentSustainedStressPascals", value.currentSustainedStressPascals());
            putNumber(data, "EstimatedImpactForceNewtons", value.estimatedImpactForceNewtons());
            putNumber(data, "EstimatedImpactStressPascals", value.estimatedImpactStressPascals());
            putNumber(data, "LastImpactSimulationSeconds", value.lastImpactSimulationSeconds());
            data.put("LastImpactSource", value.lastImpactSource());
            data.put("LastImpactOtherBodyID", value.lastImpactOtherBodyId());
            putNumber(data, "RecentDamage", value.recentDamage());
            data.put("RecentDamageSource", value.recentDamageSource());
            putNumber(data, "RecentDamageSimulationSeconds", value.recentDamageSimulationSeconds());
            data.put("RecentDamageOtherBodyID", value.recentDamageOtherBodyId());
            data.put("Failed", value.failed());
            data.put("CatastrophicFailure", value.catastrophicFailure());
            data.put("FailureSource", value.failureSource());
            data.put("FailureOtherBodyID", value.failureOtherBodyId());
            putNumber(data, "FailureSimulationSeconds", value.failureSimulationSeconds());
            return data;
        }

        @Override
        public StructuralSnapshot deserialize(DataNode data) {
            return new StructuralSnapshot(nonnegative(data.get("Integrity")), positive(data.get("MaximumIntegrity")), nonnegative(data.get("BaseYieldStrengthPascals")), nonnegative(data.get("EffectiveYieldStrengthPascals")), nonnegative(data.get("BaseUltimateStrengthPascals")), nonnegative(data.get("EffectiveUltimateStrengthPascals")), nonnegative(data.get("AccumulatedStressPascals")), nonnegative(data.get("StressCapacityPascals")), optionalNonnegative(data, "CurrentSustainedStressPascals", 0), nonnegative(data.get("EstimatedImpactForceNewtons")), nonnegative(data.get("EstimatedImpactStressPascals")), optionalAtLeastMinusOne(data, "LastImpactSimulationSeconds", -1), optionalString(data, "LastImpactSource", "none"), optionalLong(data, "LastImpactOtherBodyID", -1), nonnegative(data.get("RecentDamage")), data.get("RecentDamageSource").asString(), optionalAtLeastMinusOne(data, "RecentDamageSimulationSeconds", -1), optionalLong(data, "RecentDamageOtherBodyID", -1), data.get("Failed").asBoolean(), data.get("CatastrophicFailure").asBoolean(), data.get("FailureSource").asString(), data.get("FailureOtherBodyID").asLong(), atLeastMinusOne(data.get("FailureSimulationSeconds")));
        }
    }

    private static final class CelestialSnapshotCodec implements SerializationCodec<CelestialSnapshot> {
        @Override
        public SerializationBuffer serialize(CelestialSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Kind", value.kind());
            putNumber(data, "Radius", value.radius());
            return data;
        }

        @Override
        public CelestialSnapshot deserialize(DataNode data) {
            return new CelestialSnapshot(data.get("Kind").asEnum(CelestialBody.Kind.class), positive(data.get("Radius")));
        }
    }

    private static final class ForceSampleSnapshotCodec implements SerializationCodec<ForceSampleSnapshot> {
        @Override
        public SerializationBuffer serialize(ForceSampleSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            putNumber(data, "SimulationSeconds", value.simulationSeconds());
            putNumber(data, "Mass", value.mass());
            putNumber(data, "GravitationalMass", value.gravitationalMass());
            data.put("Position", VECTOR.serialize(value.position()));
            data.put("Velocity", VECTOR.serialize(value.velocity()));
            data.put("Force", VECTOR.serialize(value.force()));
            putNumber(data, "Torque", value.torque());
            data.put("Propulsion", VECTOR.serialize(value.propulsion()));
            return data;
        }

        @Override
        public ForceSampleSnapshot deserialize(DataNode data) {
            return new ForceSampleSnapshot(nonnegative(data.get("SimulationSeconds")), positive(data.get("Mass")), data.get("GravitationalMass").asDouble(), data.get("Position").asObject(SnapshotVector.class), data.get("Velocity").asObject(SnapshotVector.class), data.get("Force").asObject(SnapshotVector.class), data.get("Torque").asDouble(), data.get("Propulsion").asObject(SnapshotVector.class));
        }
    }

    private static final class CollisionSnapshotCodec implements SerializationCodec<CollisionSnapshot> {
        @Override
        public SerializationBuffer serialize(CollisionSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            putNumber(data, "TrueRadius", value.trueRadius());
            putNumber(data, "MaximumCompression", value.maximumCompression());
            data.put("Failed", value.failed());
            putOptionalDouble(data, "KineticEnergy", value.kineticEnergy());
            putOptionalDouble(data, "ElasticEnergy", value.elasticEnergy());
            SerializationBuffer contacts = new SerializationBuffer();
            int index = 0;
            for (CollisionSnapshot.Contact contact : value.contacts()) {
                SerializationBuffer entry = new SerializationBuffer();
                entry.put("OtherBody", contact.otherBodyId());
                entry.put("Active", contact.active());
                entry.put("PointOffset", VECTOR.serialize(contact.pointOffset()));
                entry.put("Normal", VECTOR.serialize(contact.normal()));
                putNumber(entry, "Compression", contact.compression());
                putNumber(entry, "OtherCompression", contact.otherCompression());
                entry.put("Force", VECTOR.serialize(contact.force()));
                entry.put("RigidImpulse", VECTOR.serialize(contact.rigidImpulse()));
                putOptionalDouble(entry, "DampingLoss", contact.dampingLoss());
                putOptionalDouble(entry, "FrictionLoss", contact.frictionLoss());
                putOptionalDouble(entry, "RigidNormalLoss", contact.rigidNormalLoss());
                contacts.put("Entry" + index++, entry);
            }
            contacts.put("Size", index);
            data.put("Contacts", contacts);
            if (value.failure().isPresent()) {
                var failure = value.failure().orElseThrow();
                SerializationBuffer event = new SerializationBuffer();
                event.put("Body", failure.bodyId());
                event.put("OtherBody", failure.otherBodyId());
                putNumber(event, "RequiredCompression", failure.requiredCompression());
                putNumber(event, "AvailableCompression", failure.availableCompression());
                data.put("Failure", event);
            }
            if (value.lastRigidTransfer().isPresent()) {
                var transfer = value.lastRigidTransfer().orElseThrow();
                SerializationBuffer event = new SerializationBuffer();
                event.put("OtherBody", transfer.otherBodyId());
                event.put("Impulse", VECTOR.serialize(transfer.impulse()));
                putOptionalDouble(event, "NormalLoss", transfer.normalLoss());
                putOptionalDouble(event, "FrictionLoss", transfer.frictionLoss());
                data.put("LastRigidTransfer", event);
            }
            return data;
        }

        @Override
        public CollisionSnapshot deserialize(DataNode data) {
            List<CollisionSnapshot.Contact> contacts = new ArrayList<>();
            for (DataNode entry : data.get("Contacts").entries()) {
                contacts.add(new CollisionSnapshot.Contact(nonnegativeLong(entry.get("OtherBody")), entry.get("Active").asBoolean(), entry.get("PointOffset").asObject(SnapshotVector.class), entry.get("Normal").asObject(SnapshotVector.class), nonnegative(entry.get("Compression")), nonnegative(entry.get("OtherCompression")), entry.get("Force").asObject(SnapshotVector.class), entry.get("RigidImpulse").asObject(SnapshotVector.class), optionalEnergy(entry.get("DampingLoss")), optionalEnergy(entry.get("FrictionLoss")), optionalEnergy(entry.get("RigidNormalLoss"))));
            }
            Optional<MaterialFailure> failure = Optional.empty();
            DataNode event = data.children().get("Failure");
            if (event != null) {
                failure = Optional.of(new MaterialFailure(nonnegativeLong(event.get("Body")), nonnegativeLong(event.get("OtherBody")), nonnegative(event.get("RequiredCompression")), nonnegative(event.get("AvailableCompression"))));
            }
            Optional<CollisionSnapshot.RigidTransfer> transfer = Optional.empty();
            DataNode last = data.children().get("LastRigidTransfer");
            if (last != null) {
                transfer = Optional.of(new CollisionSnapshot.RigidTransfer(nonnegativeLong(last.get("OtherBody")), last.get("Impulse").asObject(SnapshotVector.class), optionalEnergy(last.get("NormalLoss")), optionalEnergy(last.get("FrictionLoss"))));
            }
            double radius = positive(data.get("TrueRadius"));
            double maximum = nonnegative(data.get("MaximumCompression"));
            if (maximum >= radius) {
                throw new IllegalArgumentException("Snapshot compression must leave a positive core");
            }
            return new CollisionSnapshot(radius, maximum, data.get("Failed").asBoolean(), optionalEnergy(data.get("KineticEnergy")), optionalEnergy(data.get("ElasticEnergy")), contacts, failure, transfer);
        }

    /** Restores orbital energy while preserving absent values for degenerate predictions. */
    private static OptionalDouble optionalEnergy(DataNode node) {
            return node.isNull() ? OptionalDouble.empty() : OptionalDouble.of(nonnegative(node));
        }
    }

    private static final class BodyReferenceCodec implements SerializationCodec<BodyReference> {
        @Override
        public SerializationBuffer serialize(BodyReference value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Identity", IDENTITY.serialize(value.identity()));
            data.put("Physics", PHYSICS.serialize(value.physics()));
            putNumber(data, "SurfaceRadius", value.surfaceRadius());
            putComponent(data, "ColliderGeometry", value.colliderGeometry(), COLLIDER_GEOMETRY);
            return data;
        }

        @Override
        public BodyReference deserialize(DataNode data) {
            DataNode shape = data.children().get("ColliderGeometry");
            Optional<ColliderGeometrySnapshot> collider = shape == null ? Optional.empty() : Optional.of(shape.asObject(ColliderGeometrySnapshot.class));
            return new BodyReference(data.get("Identity").asObject(EntityIdentity.class), data.get("Physics").asObject(PhysicsSnapshot.class), nonnegative(data.get("SurfaceRadius")), collider);
        }
    }

    private static final class OrbitSnapshotCodec implements SerializationCodec<OrbitSnapshot> {
        @Override
        public SerializationBuffer serialize(OrbitSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Reference", REFERENCE.serialize(value.reference()));
            putOptionalDouble(data, "SurfaceSeparation", value.surfaceSeparation());
            putOptionalDouble(data, "OrbitalEnergy", value.orbitalEnergy());
            data.put("Prediction", PREDICTION.serialize(value.prediction()));
            return data;
        }

        @Override
        public OrbitSnapshot deserialize(DataNode data) {
            return new OrbitSnapshot(data.get("Reference").asObject(BodyReference.class), optionalDouble(data.get("SurfaceSeparation")), optionalDouble(data.get("OrbitalEnergy")), data.get("Prediction").asObject(OrbitPrediction.class));
        }
    }

    private static final class OrbitPredictionCodec implements SerializationCodec<OrbitPrediction> {
        @Override
        public SerializationBuffer serialize(OrbitPrediction value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Type", value.type());
            data.put("Classification", value.classification());
            data.put("RelativePosition", VECTOR.serialize(value.relativePosition()));
            data.put("RelativeVelocity", VECTOR.serialize(value.relativeVelocity()));
            putOptionalDouble(data, "GravitationalParameter", value.gravitationalParameter());
            putNumber(data, "ClearanceRadius", value.clearanceRadius());
            putOptional(data, "Elements", value.elements(), ELEMENTS);
            return data;
        }

        @Override
        public OrbitPrediction deserialize(DataNode data) {
            return new OrbitPrediction(data.get("Type").asEnum(OrbitType.class), data.get("Classification").asEnum(TrajectoryClass.class), data.get("RelativePosition").asObject(SnapshotVector.class), data.get("RelativeVelocity").asObject(SnapshotVector.class), optionalDouble(data.get("GravitationalParameter")), nonnegative(data.get("ClearanceRadius")), optional(data.get("Elements"), OrbitalElements.class));
        }
    }

    private static final class OrbitalElementsCodec implements SerializationCodec<OrbitalElements> {
        @Override
        public SerializationBuffer serialize(OrbitalElements value) {
            SerializationBuffer data = new SerializationBuffer();
            putNumber(data, "SpecificEnergy", value.specificEnergy());
            data.put("EccentricityVector", VECTOR.serialize(value.eccentricityVector()));
            putNumber(data, "Eccentricity", value.eccentricity());
            putNumber(data, "SemiLatusRectum", value.semiLatusRectum());
            putOptionalDouble(data, "SemiMajorAxis", value.semiMajorAxis());
            putNumber(data, "Periapsis", value.periapsis());
            putOptionalDouble(data, "Apoapsis", value.apoapsis());
            putNumber(data, "PeriapsisAltitude", value.periapsisAltitude());
            putOptionalDouble(data, "ApoapsisAltitude", value.apoapsisAltitude());
            putNumber(data, "AngularMomentum", value.angularMomentum());
            data.put("PeriapsisDirection", VECTOR.serialize(value.periapsisDirection()));
            data.put("Bound", value.bound());
            return data;
        }

        @Override
        public OrbitalElements deserialize(DataNode data) {
            return new OrbitalElements(data.get("SpecificEnergy").asDouble(), data.get("EccentricityVector").asObject(SnapshotVector.class), nonnegative(data.get("Eccentricity")), nonnegative(data.get("SemiLatusRectum")), optionalDouble(data.get("SemiMajorAxis")), nonnegative(data.get("Periapsis")), optionalDouble(data.get("Apoapsis")), data.get("PeriapsisAltitude").asDouble(), optionalDouble(data.get("ApoapsisAltitude")), data.get("AngularMomentum").asDouble(), data.get("PeriapsisDirection").asObject(SnapshotVector.class), data.get("Bound").asBoolean());
        }
    }

    private static final class InspectionSnapshotCodec implements SerializationCodec<InspectionSnapshot> {
        @Override
        public SerializationBuffer serialize(InspectionSnapshot value) {
            SerializationBuffer data = new SerializationBuffer();
            putOptional(data, "Reference", value.reference(), REFERENCE);
            data.put("Position", VECTOR.serialize(value.position()));
            data.put("Velocity", VECTOR.serialize(value.velocity()));
            data.put("Acceleration", VECTOR.serialize(value.acceleration()));
            putOptionalDouble(data, "SurfaceSeparation", value.surfaceSeparation());
            putOptional(data, "Orbit", value.orbit(), ORBIT);
            return data;
        }

        @Override
        public InspectionSnapshot deserialize(DataNode data) {
            return new InspectionSnapshot(optional(data.get("Reference"), BodyReference.class), data.get("Position").asObject(SnapshotVector.class), data.get("Velocity").asObject(SnapshotVector.class), data.get("Acceleration").asObject(SnapshotVector.class), optionalDouble(data.get("SurfaceSeparation")), optional(data.get("Orbit"), OrbitSnapshot.class));
        }
    }
}
