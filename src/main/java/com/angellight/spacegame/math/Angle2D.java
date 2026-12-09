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

    /** Creates a zero-radian heading along positive X. */
    public Angle2D() {
        this(0.0);
    }

    /**
     * Creates a heading from a finite angle in radians.
     *
     * @param theta finite angle in radians, positive counterclockwise
     * @throws IllegalArgumentException if the initial angle is nonfinite
     */
    public Angle2D(final double theta) {
        setAngle(theta);
    }

    /**
     * Creates a heading from finite, nonzero direction components, normalizing them as needed.
     *
     * @param cos x component of the orientation or additional rotation
     * @param sin y component paired with the supplied x direction component
     * @throws IllegalArgumentException if either component is nonfinite or the direction is zero
     */
    public Angle2D(final double cos, final double sin) {
        setHeading(cos, sin);
    }

    /** {@return the X rotation coefficient} */
    public double getCos() {
        return cos;
    }

    /** {@return the Y rotation coefficient} */
    public double getSin() {
        return sin;
    }

    /** {@return the current heading in radians, wrapped to the interval from zero inclusive to 2\u03c0 exclusive} */
    public double getTheta() {
        if (thetaDirty) {
            theta = wrap(Math.atan2(sin, cos));
            thetaDirty = false;
        }

        return theta;
    }

    /**
     * Replaces the heading from a finite angle in radians.
     *
     * @param theta finite angle in radians, positive counterclockwise
     * @throws IllegalArgumentException if the angle is nonfinite
     */
    public void setAngle(final double theta) {
        if (!Double.isFinite(theta)) {
            throw new IllegalArgumentException("Angle must be finite.");
        }

        this.cos = Math.cos(theta);
        this.sin = Math.sin(theta);
        this.thetaDirty = true;
    }

    /**
     * Replaces the heading from finite, nonzero direction components.
     *
     * @param cos x component of the orientation or additional rotation
     * @param sin y component paired with the supplied x direction component
     * @throws IllegalArgumentException if either component is nonfinite or the direction is zero
     */
    public void setHeading(final double cos, final double sin) {
        validateHeading(cos, sin);

        this.cos = cos;
        this.sin = sin;

        normalize();
        thetaDirty = true;
    }

    /**
     * Copies the stored rotation coefficients without converting through radians.
     *
     * @param heading source angle whose stored rotation coefficients are read
     */
    public void setHeading(final Angle2D heading) {
        setHeading(heading.cos, heading.sin);
    }

    /**
     * Composes the current heading with an additional angle in radians.
     *
     * @param theta finite angle in radians, positive counterclockwise
     * @throws IllegalArgumentException if the angle is nonfinite
     */
    public void addAngle(final double theta) {
        addHeading(Math.cos(theta), Math.sin(theta));
    }

    /**
     * Composes the current heading with a rotation given by finite, nonzero direction components.
     *
     * @param cos x component of the orientation or additional rotation
     * @param sin y component paired with the supplied x direction component
     * @throws IllegalArgumentException if either component is nonfinite or the direction is zero
     */
    public void addHeading(final double cos, final double sin) {
        validateHeading(cos, sin);

        double newCos = Math.fma(this.cos, cos, -this.sin * sin);
        double newSin = Math.fma(this.sin, cos, this.cos * sin);

        this.cos = newCos;
        this.sin = newSin;

        normalize();
        thetaDirty = true;
    }

    /**
     * Composes another heading using its stored coefficients without extracting its angle.
     *
     * @param heading source angle whose stored rotation coefficients are read
     */
    public void addHeading(final Angle2D heading) {
        addHeading(heading.cos, heading.sin);
    }

    /**
     * Returns the X component of this rotation without allocating a vector.
     *
     * @param x x component of the vector before rotation
     * @param y y component of the vector before rotation
     * @return the X component of this rotation without allocating a vector
     */
    public double rotateX(final double x, final double y) {
        return Math.fma(x, cos, -y * sin);
    }

    /**
     * Returns the Y component of this rotation without allocating a vector.
     *
     * @param x x component of the vector before rotation
     * @param y y component of the vector before rotation
     * @return the Y component of this rotation without allocating a vector
     */
    public double rotateY(final double x, final double y) {
        return Math.fma(x, sin, y * cos);
    }

    /**
     * Returns the X component after applying the inverse rotation without allocating a vector.
     *
     * @param x x component of the vector before rotation
     * @param y y component of the vector before rotation
     * @return the X component after applying the inverse rotation without allocating a vector
     */
    public double inverseRotateX(final double x, final double y) {
        return Math.fma(x, cos, y * sin);
    }

    /**
     * Returns the Y component after applying the inverse rotation without allocating a vector.
     *
     * @param x x component of the vector before rotation
     * @param y y component of the vector before rotation
     * @return the Y component after applying the inverse rotation without allocating a vector
     */
    public double inverseRotateY(final double x, final double y) {
        return Math.fma(-x, sin, y * cos);
    }

    /**
     * Returns a new vector rotated by this heading; the supplied vector is unchanged.
     *
     * @param vector input vector in the source axes, read without modifying it
     * @return new vector expressed after rotation by this heading
     */
    public Vec2 rotate(final Vec2 vector) {
        return new Vec2(rotateX(vector.x, vector.y), rotateY(vector.x, vector.y));
    }

    /**
     * Returns a new vector rotated by the inverse heading; the supplied vector is unchanged.
     *
     * @param vector input vector in the source axes, read without modifying it
     * @return new vector expressed after rotation by the negative of this heading
     */
    public Vec2 inverseRotate(final Vec2 vector) {
        return new Vec2(inverseRotateX(vector.x, vector.y), inverseRotateY(vector.x, vector.y));
    }

    /** Renormalizes the coefficients when their squared length drifts beyond the threshold. */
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

    /** Wraps radians into the half-open interval from zero to 2π. */
    private static double wrap(final double theta) {
        double wrapped = theta % FULL_ROTATION;

        if (wrapped < 0) {
            wrapped += FULL_ROTATION;
        }

        return wrapped >= FULL_ROTATION ? 0.0 : wrapped;
    }

    /** Rejects non-finite direction components and a zero-length direction. */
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
