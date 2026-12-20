package com.angellight.spacegame.client.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.math.Vec3;

class CameraControlsTest {
    @Test
    void arrowAndDepthKeysMoveInThreeDimensions() {
        Camera camera = new Camera(new RenderableRegistry(), new WorldScale(10));
        CameraControls controls = new CameraControls(camera);
        KeyboardState keys = new KeyboardState();
        keys.setDown(KeyboardKey.RIGHT, true);
        keys.setDown(KeyboardKey.UP, true);
        keys.setDown(KeyboardKey.PAGE_UP, true);
        controls.update(0.5, keys, 0, true);
        Vec3 focus = new Vec3(0,0,0);
        camera.getFocus(focus);
        assertEquals(30 / Math.sqrt(3), focus.x, 1e-12);
        assertEquals(focus.x, focus.y, 1e-12);
        assertEquals(focus.x, focus.z, 1e-12);
    }
}
