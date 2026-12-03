package com.angellight.spacegame.physics;

import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Configures a body's circular collision proxy and translation-only surface friction, in SI units. */
public final class CircleCollider implements Storable<CircleCollider> {
    private static final Codec CODEC = new Codec();
    private double radius;
    private double staticFriction;
    private double kineticFriction;

    /** Uses prototype friction coefficients of 0.6 static and 0.4 kinetic. */
    public CircleCollider(double radius) {
        this(radius, 0.6, 0.4);
    }

    public CircleCollider(double radius, double staticFriction, double kineticFriction) {
        setRadius(radius);
        setFriction(staticFriction, kineticFriction);
    }

    public double getRadius() {
        return radius;
    }

    /** Sets the finite, positive collision radius in meters, independently of rendered geometry. */
    public void setRadius(double radius) {
        if (!Double.isFinite(radius) || radius <= 0) {
            throw new IllegalArgumentException("Collision radius must be positive and finite");
        }
        this.radius = radius;
    }

    public double getStaticFriction() {
        return staticFriction;
    }

    public double getKineticFriction() {
        return kineticFriction;
    }

    /** Sets dimensionless coefficients atomically; both are finite and {@code 0 <= kinetic <= static}. */
    public void setFriction(double staticFriction, double kineticFriction) {
        if (!Double.isFinite(staticFriction) || !Double.isFinite(kineticFriction) || kineticFriction < 0 || staticFriction < kineticFriction) {
            throw new IllegalArgumentException("Friction must be finite with 0 <= kinetic <= static");
        }
        this.staticFriction = staticFriction;
        this.kineticFriction = kineticFriction;
    }

    @Override
    public SerializationCodec<CircleCollider> getCodec() {
        return CODEC;
    }

    /** Converts the radius and friction coefficients using the constructor's validation. */
    public static final class Codec implements SerializationCodec<CircleCollider> {
        @Override
        public SerializationBuffer serialize(CircleCollider object) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("radius", object.radius);
            data.put("StaticFriction", object.staticFriction);
            data.put("KineticFriction", object.kineticFriction);
            return data;
        }

        @Override
        public CircleCollider deserialize(DataNode data) {
            return new CircleCollider(data.get("radius").asDouble(), data.get("StaticFriction").asDouble(), data.get("KineticFriction").asDouble());
        }
    }
}
