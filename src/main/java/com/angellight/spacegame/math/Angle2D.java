package com.angellight.spacegame.math;

import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Stores a 2D heading as synchronized rotation coefficients and a wrapped angle in radians. */
public final class Angle2D implements Storable<Angle2D> {
    private static final Codec CODEC = new Codec();
    private static final double FULL_ROTATION = 2 * Math.PI;
    private static final double NORMALIZATION_THRESHOLD = 1e-12;

    private double cos;
    private double sin;
    private double theta;
    private boolean thetaDirty;

    public Angle2D() {
        this(0.0);
    }

    public Angle2D(final double theta) {
        setAngle(theta);
    }

    public Angle2D(final double cos, final double sin) {
        setHeading(cos, sin);
    }

    public double getCos() {
        return cos;
    }

    public double getSin() {
        return sin;
    }

    public double getTheta() {
        if (thetaDirty) {
            theta = wrap(Math.atan2(sin, cos));
            thetaDirty = false;
        }

        return theta;
    }

    public void setAngle(final double theta) {
        if (!Double.isFinite(theta)) {
            throw new IllegalArgumentException("Angle must be finite.");
        }

        this.cos = Math.cos(theta);
        this.sin = Math.sin(theta);
        this.thetaDirty = true;
    }

    public void setHeading(final double cos, final double sin) {
        validateHeading(cos, sin);

        this.cos = cos;
        this.sin = sin;

        normalize();
        thetaDirty = true;
    }

    public void addAngle(final double theta) {
        addHeading(Math.cos(theta), Math.sin(theta));
    }

    public void addHeading(final double cos, final double sin) {
        validateHeading(cos, sin);

        double newCos = this.cos * cos - this.sin * sin;
        double newSin = this.sin * cos + this.cos * sin;

        this.cos = newCos;
        this.sin = newSin;

        normalize();
        thetaDirty = true;
    }

    public Vec2 rotate(final Vec2 vector) {
        return new Vec2(vector.x * cos - vector.y * sin, vector.x * sin + vector.y * cos);
    }

    public Vec2 inverseRotate(final Vec2 vector) {
        return new Vec2(vector.x * cos + vector.y * sin, vector.y * cos - vector.x * sin);
    }

    private void normalize() {
        double lengthSquared = cos * cos + sin * sin;

        if (Math.abs(lengthSquared - 1.0) > NORMALIZATION_THRESHOLD) {
            double scale = Math.max(Math.abs(cos), Math.abs(sin));

            cos /= scale;
            sin /= scale;

            double length = Math.sqrt(cos * cos + sin * sin);

            cos /= length;
            sin /= length;
        }
    }

    private static double wrap(final double theta) {
        double wrapped = theta % FULL_ROTATION;

        if (wrapped < 0) {
            wrapped += FULL_ROTATION;
        }

        return wrapped >= FULL_ROTATION ? 0.0 : wrapped;
    }

    private static void validateHeading(final double cos, final double sin) {
        if (!Double.isFinite(cos) || !Double.isFinite(sin)) {
            throw new IllegalArgumentException("Heading must be finite.");
        }

        if (cos == 0 && sin == 0) {
            throw new IllegalArgumentException("Heading cannot have zero length.");
        }
    }

    @Override
    public SerializationCodec<Angle2D> getCodec() {
        return CODEC;
    }

    /** Stores exact heading coefficients and reconstructs the derived angle lazily. */
    public static final class Codec implements SerializationCodec<Angle2D> {
        @Override
        public SerializationBuffer serialize(Angle2D object) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("cos", object.cos);
            data.put("sin", object.sin);
            return data;
        }

        @Override
        public Angle2D deserialize(DataNode data) {
            double cosine = data.get("cos").asDouble();
            double sine = data.get("sin").asDouble();
            validateHeading(cosine, sine);
            double lengthSquared = cosine * cosine + sine * sine;
            if (!Double.isFinite(lengthSquared) || Math.abs(lengthSquared - 1) > NORMALIZATION_THRESHOLD) {
                throw new IllegalArgumentException("Heading coefficients must be normalized");
            }
            Angle2D angle = new Angle2D();
            angle.cos = cosine;
            angle.sin = sine;
            angle.thetaDirty = true;
            return angle;
        }
    }
}
