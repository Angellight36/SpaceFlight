package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.Angle2D;

/** An immutable occupied region in local coordinates, independent of physics and rendering. */
public sealed interface Geometry permits Circle, ConvexPolygon, OrientedBox, CompoundGeometry {
    /** Radius of a conservative enclosing disk centered at the local origin. */
    double boundingRadius();

    /** Largest projection of any occupied point onto the given direction. */
    double support(double nx, double ny);

    /** Tests the closed occupied region. */
    boolean contains(double x, double y);

    /** Computes occupied area, centroid, and centroidal inertia at uniform density. */
    default MassProperties massProperties(double mass) {
        return GeometryMass.measure(this, mass);
    }

    /** Places this geometry without altering its local definition. */
    default CompoundGeometry.Part transform(double x, double y, Angle2D heading) {
        return new CompoundGeometry.Part(this, x, y, heading.getTheta());
    }
}
