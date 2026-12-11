package com.angellight.spacegame.client.camera;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;


import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.render.transform.WorldScale;

import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;

/** Checks camera input edges and screen-consistent panning. */
class CameraControlsTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void panUsesDisplayScaleAndOriginalStepWithoutChangingPhysicalState() {
        RenderableRegistry visuals = new RenderableRegistry();
        CelestialBody body = BodyFactory.planet(TEST_IDS).build();
        visuals.add(body.renderable, true);
        Camera camera = new Camera(visuals, new WorldScale(2));
        CameraControls controls = new CameraControls(camera);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.UP, true);
        keyboard.setDown(KeyboardKey.RIGHT, true);
        controls.update(0.25, keyboard, 0);
        double firstDistance = 100 / (2 * Math.sqrt(2));
        assertEquals(firstDistance, camera.getX(), 1e-9);
        assertEquals(firstDistance, camera.getY(), 1e-9);
        assertFalse(camera.isFollowing());
        camera.zoom(-1);
        controls.update(0.25, keyboard, 0);
        assertEquals(firstDistance + 100 / (2.4 * Math.sqrt(2)), camera.getX(), 1e-9);
        assertEquals(0, body.physicalBody.getPosition().x);
        assertEquals(0, body.physicalBody.getPosition().y);
    }

    @Test
    void heldToggleAndTargetKeysActOncePerPress() {
        RenderableRegistry visuals = new RenderableRegistry();
        CelestialBody first = BodyFactory.planet(TEST_IDS).build();
        CelestialBody second = BodyFactory.moon(TEST_IDS).position(1000, 0).build();
        visuals.add(first.renderable, true);
        visuals.add(second.renderable);
        Camera camera = new Camera(visuals, new WorldScale(2));
        CameraControls controls = new CameraControls(camera);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.SPACE, true);
        controls.update(0.01, keyboard, 0);
        controls.update(0.01, keyboard, 0);
        assertFalse(camera.isFollowing());
        keyboard.setDown(KeyboardKey.SPACE, false);
        controls.update(0.01, keyboard, 0);
        keyboard.setDown(KeyboardKey.SPACE, true);
        controls.update(0.01, keyboard, 0);
        assertTrue(camera.isFollowing());
        keyboard.setDown(KeyboardKey.SPACE, false);
        controls.update(0.01, keyboard, 0);
        assertSame(first.renderable, camera.getFollowTarget());
        keyboard.setDown(KeyboardKey.D, true);
        controls.update(0.01, keyboard, 0);
        controls.update(0.01, keyboard, 0);
        assertSame(second.renderable, camera.getFollowTarget());
        keyboard.setDown(KeyboardKey.D, false);
        controls.update(0.01, keyboard, 0);
        keyboard.setDown(KeyboardKey.A, true);
        controls.update(0.01, keyboard, 0.5);
        assertSame(first.renderable, camera.getFollowTarget());
        assertEquals(2 * Math.pow(1.2, -0.5), camera.getWorldScale().getPixelsPerWorldUnit(), 1e-12);
    }

}
