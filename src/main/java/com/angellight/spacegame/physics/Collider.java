package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Owns a physical body's collision material, undeformed shape and transient contact cuts. */
public class Collider implements Storable<Collider> {
    private static final Codec CODEC = new Codec();
    private Geometry geometry;
    private double radius;
    private double staticFriction;
    private double kineticFriction;
    private CollisionMaterial material = CollisionMaterial.RIGID;
    private boolean failed;
    private PhysicalBody owner;
    private final List<ContactPlane> contactPlanes = new ArrayList<>();

    /** Uses 0.6 static and 0.4 kinetic friction. Compound shapes currently use a box proxy. */
    public Collider(Geometry geometry) {
        this(geometry, 0.6, 0.4);
    }

    /** Creates a collider with the supplied local shape and dimensionless friction coefficients. */
    public Collider(Geometry geometry, double staticFriction, double kineticFriction) {
        setGeometry(geometry);
        setFriction(staticFriction, kineticFriction);
    }

    /** Returns the undeformed collision shape in collider-local coordinates. */
    public final Geometry getGeometry() { return geometry; }

    /** Replaces the immutable shape and invalidates prior contact cuts. */
    public final void setGeometry(Geometry shape) {
        Objects.requireNonNull(shape, "geometry");
        Geometry proxy = shape instanceof CompoundGeometry compound ? compound.boundingBox() : shape;
        double bound = proxy.boundingRadius();
        if (!(bound > 0) || !Double.isFinite(bound)) {
            throw new IllegalArgumentException("Collider bounding radius must be positive and finite");
        }
        requireCore(proxy, material);
        geometry = proxy;
        radius = bound;
        clearContactPlanes();
    }

    /** Radius of the undeformed circle, or a conservative enclosing radius for another shape. */
    public final double getRadius() { return radius; }

    /** Replaces a circular collider's geometry; other shapes use setGeometry. */
    public final void setRadius(double radius) {
        if (!(geometry instanceof Circle)) {
            throw new IllegalStateException("Only a circle has a configurable radius");
        }
        setGeometry(new Circle(radius));
    }

    /** Returns normal contact properties, independently of friction. */
    public final CollisionMaterial getMaterial() { return material; }

    /** Sets contact properties while retaining a positive core under any combination of cuts. */
    public final void setMaterial(CollisionMaterial material) {
        Objects.requireNonNull(material, "material");
        requireCore(geometry, material);
        this.material = material;
        clearContactPlanes();
    }

    /** Rejects compression limits that could remove the shape's entire interior core. */
    private static void requireCore(Geometry geometry, CollisionMaterial material) {
        if (material.maxCompression() == 0) {
            return;
        }
        double clearance;
        if (geometry instanceof Circle circle) {
            clearance = circle.radius();
        } else if (geometry instanceof OrientedBox box) {
            clearance = Math.min(box.halfWidth(), box.halfHeight());
        } else {
            ConvexPolygon polygon = (ConvexPolygon) geometry;
            Point center = polygon.massProperties(1).centerOfMass();
            List<Point> vertices = polygon.vertices();
            clearance = Double.POSITIVE_INFINITY;
            for (int i = 0; i < vertices.size(); i++) {
                Point a = vertices.get(i);
                Point b = vertices.get((i + 1) % vertices.size());
                double dx = b.x() - a.x();
                double dy = b.y() - a.y();
                double inwardDistance = (dx * (center.y() - a.y()) - dy * (center.x() - a.x())) / Math.hypot(dx, dy);
                clearance = Math.min(clearance, inwardDistance);
            }
        }
        if (material.maxCompression() >= clearance) {
            throw new IllegalArgumentException("Maximum compression must leave a positive core");
        }
    }

    /** Reports a failed surface, which no longer participates in collision. */
    public final boolean isFailed() { return failed; }

    /** Returns an immutable snapshot of the current cuts in collider coordinates. */
    public final List<ContactPlane> getContactPlanes() { return List.copyOf(contactPlanes); }

    /** Returns an immutable snapshot of the true geometry and current deformation. */
    public final EffectiveGeometry getEffectiveGeometry() { return new EffectiveGeometry(geometry, contactPlanes, failed); }

    /** Tests the current effective region in collider coordinates without copying the cuts. */
    public final boolean containsEffective(double x, double y) {
        return EffectiveGeometry.contains(geometry, contactPlanes, failed, x, y);
    }

    /** Clears derived compression cuts before the solver rebuilds current contact geometry. */
    void clearContactPlanes() { contactPlanes.clear(); }

    /** Adds a contact's local deformation plane to this collider's effective shape. */
    void addContactPlane(ContactPlane plane) { contactPlanes.add(plane); }

    /** Assigns the owning body, rejecting simultaneous ownership by another body. */
    void attach(PhysicalBody body) {
        if (owner != null && owner != body) {
            throw new IllegalArgumentException("A collision surface can belong to only one physical body");
        }
        owner = body;
    }

    /** Releases ownership and removes cuts derived from the old body's contacts. */
    void detach() {
        owner = null;
        clearContactPlanes();
    }

    /** Marks the surface failed and discards its contact cuts. */
    void fail() {
        failed = true;
        clearContactPlanes();
    }

    /** Keeps the same compliant geometry and makes a failed interim wreck unbreakable. */
    public final void restoreAsWreck() {
        if (!failed) {
            throw new IllegalStateException("Only a failed collider can become wreckage");
        }
        setMaterial(new CollisionMaterial(material.stiffness(), material.damping(), material.maxCompression(), false, material.restitution()));
        failed = false;
    }

    /** Outward unit normal, inward compression, and optional undeformed support distance. */
    public record ContactPlane(double normalX, double normalY, double compression, double supportDistance) {
        public ContactPlane(double normalX, double normalY, double compression) {
            this(normalX, normalY, compression, Double.NaN);
        }
    }

    /** An immutable intersection of an undeformed shape and its active contact half-planes. */
    public record EffectiveGeometry(Geometry geometry, List<ContactPlane> contactPlanes, boolean failed) {
        public EffectiveGeometry {
            Objects.requireNonNull(geometry, "geometry");
            contactPlanes = List.copyOf(contactPlanes);
        }

        /** Tests membership using the unchanged true geometry followed by each cut. */
        public boolean contains(double x, double y) { return contains(geometry, contactPlanes, failed, x, y); }

        private static boolean contains(Geometry geometry, List<ContactPlane> cuts, boolean failed, double x, double y) {
            if (failed || !geometry.contains(x, y)) {
                return false;
            }
            for (ContactPlane plane : cuts) {
                double original = plane.supportDistance();
                if (Double.isNaN(original)) {
                    original = geometry.support(plane.normalX(), plane.normalY());
                }
                if (x * plane.normalX() + y * plane.normalY() > original - plane.compression()) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Returns the dimensionless static friction coefficient. */
    public final double getStaticFriction() { return staticFriction; }

    /** Returns the dimensionless kinetic friction coefficient. */
    public final double getKineticFriction() { return kineticFriction; }

    /** Sets dimensionless coefficients atomically; both are finite and {@code 0 <= kinetic <= static}. */
    public final void setFriction(double staticFriction, double kineticFriction) {
        if (!Double.isFinite(staticFriction) || !Double.isFinite(kineticFriction) || kineticFriction < 0 || staticFriction < kineticFriction) {
            throw new IllegalArgumentException("Friction must be finite with 0 <= kinetic <= static");
        }
        this.staticFriction = staticFriction;
        this.kineticFriction = kineticFriction;
    }

    @Override
    public final SerializationCodec<Collider> getCodec() { return CODEC; }

    /** Stores the true geometry and material while retaining compatibility with radius-only saves. */
    public static final class Codec implements SerializationCodec<Collider> {
        @Override
        public SerializationBuffer serialize(Collider object) {
            SerializationBuffer data = new SerializationBuffer();
            if (object.geometry instanceof Circle circle) {
                data.put("radius", circle.radius());
            }
            else {
                data.put("Geometry", GeometryCodec.INSTANCE.serialize(object.geometry));
            }
            data.put("StaticFriction", object.staticFriction);
            data.put("KineticFriction", object.kineticFriction);
            if (!object.material.equals(CollisionMaterial.RIGID) || object.failed) {
                SerializationBuffer material = new SerializationBuffer();
                material.put("Stiffness", object.material.stiffness());
                material.put("Damping", object.material.damping());
                material.put("MaxCompression", object.material.maxCompression());
                material.put("Breakable", object.material.breakable());
                material.put("Restitution", object.material.restitution());
                material.put("Failed", object.failed);
                data.put("Material", material);
            }
            return data;
        }

        @Override
        public Collider deserialize(DataNode data) {
            double staticFriction = data.get("StaticFriction").asDouble();
            double kineticFriction = data.get("KineticFriction").asDouble();
            Collider collider;
            if (data.children().containsKey("Geometry")) {
                collider = new Collider(GeometryCodec.INSTANCE.deserialize(data.get("Geometry")), staticFriction, kineticFriction);
            } else {
                collider = new CircleCollider(data.get("radius").asDouble(), staticFriction, kineticFriction);
            }
            DataNode material = data.children().get("Material");
            if (material != null) {
                collider.setMaterial(new CollisionMaterial(material.get("Stiffness").asDouble(), material.get("Damping").asDouble(), material.get("MaxCompression").asDouble(), material.get("Breakable").asBoolean(), material.get("Restitution").asDouble()));
                if (material.get("Failed").asBoolean()) {
                    collider.fail();
                }
            }
            return collider;
        }
    }
}
