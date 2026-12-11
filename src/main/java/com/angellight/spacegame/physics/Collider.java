package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Owns one physical body's convex collision shape, friction and restitution. */
public class Collider implements Storable<Collider> {
    private static final Codec CODEC = new Codec();
    private Geometry geometry;
    private double radius;
    private double staticFriction;
    private double kineticFriction;
    private double restitution;
    private PhysicalBody owner;

    /**
     * Uses 0.6 static and 0.4 kinetic friction. Compound shapes currently use a box proxy.
     *
     * @param geometry initial shape in collider-local coordinates, reduced to a bounding box for compound shapes
     */
    public Collider(Geometry geometry) {
        this(geometry, 0.6, 0.4);
    }

    /**
     * Creates a collider with the supplied local shape and dimensionless friction coefficients.
     *
     * @param geometry initial shape in collider-local coordinates, reduced to a bounding box for compound shapes
     * @param staticFriction dimensionless coefficient limiting friction before sliding
     * @param kineticFriction dimensionless coefficient for sliding, at most the static coefficient
     */
    public Collider(Geometry geometry, double staticFriction, double kineticFriction) {
        setGeometry(geometry);
        setFriction(staticFriction, kineticFriction);
    }

    /** {@return the convex proxy in collider-local coordinates} */
    public final Geometry getGeometry() { return geometry; }

    /**
     * Replaces the immutable shape and updates its conservative bounding radius.
     *
     * @param shape replacement local shape with a positive finite bounding radius
     * @throws IllegalArgumentException if the bounding radius is not positive and finite
     */
    public final void setGeometry(Geometry shape) {
        Objects.requireNonNull(shape, "geometry");
        Geometry proxy = shape instanceof CompoundGeometry compound ? compound.boundingBox() : shape;
        double bound = proxy.boundingRadius();
        if (!(bound > 0) || !Double.isFinite(bound)) {
            throw new IllegalArgumentException("Collider bounding radius must be positive and finite");
        }
        geometry = proxy;
        radius = bound;
    }

    /** {@return the exact circle radius or a conservative enclosing radius for another shape} */
    public final double getRadius() { return radius; }

    /**
     * Replaces a circular collider's geometry; other shapes use setGeometry.
     *
     * @param radius positive finite radius in meters
     * @throws IllegalArgumentException if the radius is nonpositive or nonfinite
     * @throws IllegalStateException if the collider is not a circle
     */
    public final void setRadius(double radius) {
        if (!(geometry instanceof Circle)) {
            throw new IllegalStateException("Only a circle has a configurable radius");
        }
        setGeometry(new Circle(radius));
    }

    /** {@return the dimensionless coefficient of normal impact speed retained after contact} */
    public final double getRestitution() { return restitution; }

    /**
     * Sets restitution to a finite value between zero and one.
     *
     * @param restitution fraction of approaching normal speed retained in a rebound, between zero and one
     *     inclusive
     * @throws IllegalArgumentException if the coefficient is outside the finite range from zero to one
     */
    public final void setRestitution(double restitution) {
        if (!Double.isFinite(restitution) || restitution < 0 || restitution > 1) {
            throw new IllegalArgumentException("Restitution must be between zero and one");
        }
        this.restitution = restitution;
    }

    /** Assigns the owning body, rejecting simultaneous ownership by another body. */
    void attach(PhysicalBody body) {
        if (owner != null && owner != body) {
            throw new IllegalArgumentException("A collision surface can belong to only one physical body");
        }
        owner = body;
    }

    /** Releases ownership after this collider is removed from its physical body. */
    void detach() {
        owner = null;
    }

    /** {@return the dimensionless static friction coefficient} */
    public final double getStaticFriction() { return staticFriction; }

    /** {@return the dimensionless kinetic friction coefficient} */
    public final double getKineticFriction() { return kineticFriction; }

    /**
     * Sets both dimensionless friction coefficients together so their ordering is validated before either changes.
     *
     * @param staticFriction dimensionless coefficient limiting friction before sliding
     * @param kineticFriction dimensionless coefficient for sliding, at most the static coefficient
     * @throws IllegalArgumentException if either coefficient is nonfinite or {@code 0 <= kineticFriction <=
     *     staticFriction} does not hold
     */
    public final void setFriction(double staticFriction, double kineticFriction) {
        if (!Double.isFinite(staticFriction) || !Double.isFinite(kineticFriction) || kineticFriction < 0 || staticFriction < kineticFriction) {
            throw new IllegalArgumentException("Friction must be finite with 0 <= kinetic <= static");
        }
        this.staticFriction = staticFriction;
        this.kineticFriction = kineticFriction;
    }

    @Override
    public final SerializationCodec<Collider> getCodec() { return CODEC; }

    /** Stores the collider's shape and rigid contact coefficients. */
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
            data.put("Restitution", object.restitution);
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
            collider.setRestitution(data.get("Restitution").asDouble());
            return collider;
        }
    }
}
