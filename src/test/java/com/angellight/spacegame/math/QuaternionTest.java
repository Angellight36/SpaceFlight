package com.angellight.spacegame.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Verifies rotation composition and tensor calculations used by the 3D simulation. */
class QuaternionTest {
    @Test
    void compositionAppliesLocalRotationFirst() {
        Quaternion x = new Quaternion(Math.sin(Math.PI / 4), 0, 0, Math.cos(Math.PI / 4));
        Quaternion y = new Quaternion(0, Math.sin(Math.PI / 4), 0, Math.cos(Math.PI / 4));
        Quaternion combined = new Quaternion();
        Quaternion.multiply(y, x, combined);
        Vec3 direction = new Vec3(0, 1, 0);
        combined.rotate(direction, direction);
        assertEquals(1, direction.x, 1e-12);
        assertEquals(0, direction.y, 1e-12);
        assertEquals(0, direction.z, 1e-12);
        combined.inverseRotate(direction, direction);
        assertEquals(0, direction.x, 1e-12);
        assertEquals(1, direction.y, 1e-12);
        assertEquals(0, direction.z, 1e-12);
    }

    @Test
    void tensorSolveRecoversAngularVelocity() {
        InertiaTensor tensor = new InertiaTensor(4, 5, 6, 0.5, -0.25, 0.75);
        Vec3 value = new Vec3(1, -2, 3);
        Vec3 momentum = new Vec3(0, 0, 0);
        tensor.multiply(value, momentum);
        tensor.solve(momentum, momentum);
        assertEquals(value.x, momentum.x, 1e-12);
        assertEquals(value.y, momentum.y, 1e-12);
        assertEquals(value.z, momentum.z, 1e-12);
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                InertiaTensor.diagonal(1, 0, 1);
            }
        });
    }
}
