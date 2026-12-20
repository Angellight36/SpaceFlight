package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Shared spatial assertions and independent physical components for native tests. */
final class SpatialTestSupport {
    private SpatialTestSupport() { }
    static void vector(Vec3 actual, double x, double y, double z, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
        assertEquals(z, actual.z, tolerance);
    }
    static void vector(Vec3 actual, Vec3 expected, double tolerance) { vector(actual, expected.x, expected.y, expected.z, tolerance); }
    static Quaternion rotation(double x, double y, double z) {
        Quaternion result = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(x, y, z), result);
        return result;
    }
    static void orientation(Quaternion actual, Quaternion expected, double tolerance) {
        vector(actual.rotate(new Vec3(1, 0, 0)), expected.rotate(new Vec3(1, 0, 0)), tolerance);
        vector(actual.rotate(new Vec3(0, 1, 0)), expected.rotate(new Vec3(0, 1, 0)), tolerance);
        vector(actual.rotate(new Vec3(0, 0, 1)), expected.rotate(new Vec3(0, 0, 1)), tolerance);
    }
    static PhysicalComponent body(GameState state, double x, double y, double z) {
        return body(state, new Sphere(0.25), 2, new Vec3(x, y, z));
    }
    static PhysicalComponent body(GameState state, Geometry geometry, double mass, Vec3 position) {
        PhysicalComponent result = state.construction.createPhysicalComponent(geometry, mass, geometry.massProperties(mass).centerOfMass().vector(), geometry.massProperties(mass).inertia());
        result.setPosition(position);
        state.construction.registerForPhysics(result);
        return result;
    }
}
