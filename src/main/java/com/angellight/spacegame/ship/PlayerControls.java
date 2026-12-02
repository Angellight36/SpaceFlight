package com.angellight.spacegame.ship;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;

/** Maps independent mouse drags to zoom-independent world-axis thrust and ship-local attachment points. */
public final class PlayerControls implements SpaceShipControls {
    public static final double MAX_THRUST_NEWTONS = 5;
    public static final double DEFAULT_THRUST_DISTANCE_PIXELS = 200;
    private final double thrustDistancePixels;
    private final Drag primary = new Drag();
    private final Drag secondary = new Drag();
    private float timeAcceleration = 1;
    private boolean increaseTimeWasDown;
    private boolean decreaseTimeWasDown;

    public PlayerControls() {
        this(DEFAULT_THRUST_DISTANCE_PIXELS);
    }

    /** Configures the screen displacement required to reach the fixed thrust cap. */
    public PlayerControls(double thrustDistancePixels) {
        if (!Double.isFinite(thrustDistancePixels) || thrustDistancePixels <= 0) {
            throw new IllegalArgumentException("Thrust distance must be positive and finite");
        }
        this.thrustDistancePixels = thrustDistancePixels;
    }

    @Override
    public SpaceShipIntent collectIntent(KeyboardState keyboard, MouseInput mouse, SpaceShipView currentShip) {
        if (!mouse.isPositionKnown() || !mouse.isScreenPositionKnown()) {
            primary.active = false;
            secondary.active = false;
            return SpaceShipIntent.NONE;
        }
        updateDrag(primary, MouseButton.PRIMARY, false, mouse, currentShip);
        updateDrag(secondary, MouseButton.SECONDARY, true, mouse, currentShip);
        // Secondary wins while both are held; each button keeps its own original anchor.
        Drag drag = secondary.active ? secondary : primary;
        if (!drag.active) {
            return SpaceShipIntent.NONE;
        }
        double dx = mouse.getScreenX() - drag.startX;
        double dy = drag.startY - mouse.getScreenY();
        double distance = Math.hypot(dx, dy);
        if (distance == 0) {
            return SpaceShipIntent.NONE;
        }
        double magnitude = MAX_THRUST_NEWTONS * Math.min(distance / thrustDistancePixels, 1);
        return new SpaceShipIntent(new Vec2(dx / distance * magnitude, dy / distance * magnitude), drag.localOffset);
    }

    private void updateDrag(Drag drag, MouseButton button, boolean offCenter, MouseInput mouse, SpaceShipView ship) {
        if (!mouse.isButtonDown(button)) {
            drag.active = false;
            return;
        }
        MouseInput.Press press = mouse.getPress(button);
        if (!drag.active || press != drag.press) {
            drag.active = true;
            drag.press = press;
            drag.startX = press == null ? mouse.getScreenX() : press.getScreenX();
            drag.startY = press == null ? mouse.getScreenY() : press.getScreenY();
            drag.localOffset = new Vec2(0, 0);
            if (offCenter) {
                Vec2 click = press == null ? new Vec2(mouse.getWorldXDouble(), mouse.getWorldYDouble())
                        : new Vec2(press.getWorldX(), press.getWorldY());
                drag.localOffset = ship.getHeading().inverseRotate(VectorMath.subtract(click, ship.getPositionView()));
            }
        }
    }

    private static final class Drag {
        private boolean active;
        private MouseInput.Press press;
        private double startX;
        private double startY;
        private Vec2 localOffset = new Vec2(0, 0);
    }

    /** '[' increases and ']' decreases by one per press; zero pauses and holding a key never repeats. */
    @Override
    public float collectTimeAcceleration(KeyboardState keyboard) {
        boolean increaseDown = keyboard.isDown(KeyboardKey.OPEN_BRACKET);
        boolean decreaseDown = keyboard.isDown(KeyboardKey.CLOSE_BRACKET);
        if (increaseDown && !increaseTimeWasDown) {
            timeAcceleration++;
        }
        if (decreaseDown && !decreaseTimeWasDown) {
            timeAcceleration--;
        }
        increaseTimeWasDown = increaseDown;
        decreaseTimeWasDown = decreaseDown;
        timeAcceleration = Math.max(0, timeAcceleration);
        return timeAcceleration;
    }
}
