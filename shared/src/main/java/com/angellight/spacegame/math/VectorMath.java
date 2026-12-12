package com.angellight.spacegame.math;

/** Vector operations that leave inputs unchanged and allocate fresh vector results. */
public final class VectorMath {
    private VectorMath() {
    }

    /**
     * Returns the component-wise sum in a new vector.
     *
     * @param first first operand in the common coordinate system
     * @param second second operand in the same coordinate system as the first
     * @return the component-wise sum in a new vector
     */
    public static Vec2 add(Vec2 first, Vec2 second) {
        return new Vec2(first.x + second.x, first.y + second.y);
    }

    /**
     * Returns the component-wise sum of any number of vectors; an empty sum is zero.
     *
     * @param vecs vectors to add in the supplied order
     * @return the component-wise sum of any number of vectors; an empty sum is zero
     */
    public static Vec2 sum(Vec2... vecs) {
        double x = 0;
        double y = 0;

        for (Vec2 vec : vecs) {
            x += vec.x;
            y += vec.y;
        }

        return new Vec2(x, y);
    }

    /**
     * Returns first minus second in a new vector.
     *
     * @param first vector to subtract from
     * @param second vector to subtract
     * @return first minus second in a new vector
     */
    public static Vec2 subtract(Vec2 first, Vec2 second) {
        return new Vec2(first.x - second.x, first.y - second.y);
    }

    /**
     * Returns a new vector with both components multiplied by the scalar.
     *
     * @param vector vector whose components supply the operand
     * @param scalar factor applied to both components
     * @return a new vector with both components multiplied by the scalar
     */
    public static Vec2 scale(Vec2 vector, double scalar) {
        return new Vec2(vector.x * scalar, vector.y * scalar);
    }

    /**
     * Returns the scalar dot product.
     *
     * @param first first operand in the common coordinate system
     * @param second second operand in the same coordinate system as the first
     * @return the scalar dot product
     */
    public static double dot(Vec2 first, Vec2 second) {
        return first.x * second.x + first.y * second.y;
    }

    /**
     * Returns the Euclidean magnitude without changing the vector.
     *
     * @param vector vector whose components supply the operand
     * @return the Euclidean magnitude without changing the vector
     */
    public static double length(Vec2 vector) {
        return Math.hypot(vector.x, vector.y);
    }

    /**
     * Returns the Euclidean distance between two points represented by vectors.
     *
     * @param first coordinates of the first point
     * @param second coordinates of the second point in the same frame
     * @return the Euclidean distance between two points represented by vectors
     */
    public static double distance(Vec2 first, Vec2 second) {
        return Math.hypot(first.x - second.x, first.y - second.y);
    }

    /**
     * Returns a unit vector in the same direction, or a new zero vector for zero input.
     *
     * @param vector vector whose components supply the operand
     * @return a unit vector in the same direction, or a new zero vector for zero input
     */
    public static Vec2 normalize(Vec2 vector) {
        double largestComponent = Math.max(Math.abs(vector.x), Math.abs(vector.y));
        if (largestComponent == 0) {
            return new Vec2(0, 0);
        }

        // Rescale first to avoid overflow and underflow when calculating the length.
        double x = vector.x / largestComponent;
        double y = vector.y / largestComponent;
        double length = Math.hypot(x, y);
        return new Vec2(x / length, y / length);
    }
}
