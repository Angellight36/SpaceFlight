package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.Angle2D;

/** An immutable occupied region in local coordinates, independent of physics and rendering. */
public interface Geometry {
    /**
     * Radius of a conservative enclosing disk centered at the local origin.
     *
     * @return radius in meters of the conservative disk around the local origin
     */
    double boundingRadius();

    /**
     * Largest projection of any occupied point onto the given direction.
     *
     * @param nx x component of the projection direction in local axes
     * @param ny y component of the projection direction in local axes
     * @return maximum dot product of the supplied direction with points in the shape
     */
    double support(double nx, double ny);

    /**
     * Tests the closed occupied region.
     *
     * @param x x coordinate of the test point in local meters
     * @param y y coordinate of the test point in local meters
     * @return {@code true} when the point lies on or inside the occupied region
     */
    boolean contains(double x, double y);

    /**
     * Computes occupied area, centroid, and centroidal inertia at uniform density.
     *
     * @param mass positive finite total inertial mass in kilograms for the uniform-density calculation
     * @return occupied area, local centroid, and inertia about that centroid at the given mass
     *
     * Built-in geometries provide this calculation. A custom geometry can override it when uniform-density mass
     * properties are needed; construction occupancy itself does not require this calculation.
     *
     * @throws IllegalArgumentException if mass is nonpositive or nonfinite, or the resulting area or inertia is
     *     invalid
     * @throws UnsupportedOperationException when a custom geometry has not supplied a mass-properties calculation
     */
    default GeometryMassProperties massProperties(double mass) {
        return GeometryMass.measure(this, mass);
    }

    /**
     * Places this geometry without altering its local definition.
     *
     * @param x x translation into the enclosing frame, in meters
     * @param y y translation into the enclosing frame, in meters
     * @param heading rotation to apply relative to the enclosing local axes
     * @return placed part that references this immutable geometry
     */
    default CompoundGeometry.Part transform(double x, double y, Angle2D heading) {
        return new CompoundGeometry.Part(this, x, y, heading.getTheta());
    }
}
