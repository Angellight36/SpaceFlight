package com.angellight.spacegame.client.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

class CameraTest {
    @Test
    void movementUsesCameraAxesAndZoomChangesDistance() {
        Camera camera = new Camera(new RenderableRegistry(), new WorldScale(10));
        Quaternion rotation = new Quaternion();
        Quaternion.fromRotationVector(new Vec3(0, Math.PI / 2, 0), rotation);
        camera.setOrientation(rotation);
        camera.move(new Vec3(0, 0, 3));
        Vec3 focus = new Vec3(0,0,0);
        camera.getFocus(focus);
        assertEquals(3, focus.x, 1e-12);
        assertEquals(0, focus.z, 1e-12);
        double distance = camera.distance();
        camera.zoom(-1);
        assertEquals(distance / 1.2, camera.distance(), 1e-12);
    }
}
