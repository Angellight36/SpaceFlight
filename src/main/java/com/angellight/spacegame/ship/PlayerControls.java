package com.angellight.spacegame.ship;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.ui.InteractiveUIComponent;
import com.angellight.spacegame.ui.MousePosition;

/** Handles time controls and invisible viewport fallback drags for the piloted ship. */
public final class PlayerControls implements SpaceShipControls, InteractiveUIComponent {
    /** Maximum magnitude of the force requested by a mouse drag, in newtons. */
    public static final double MAX_THRUST_NEWTONS = 5;
    /** Default displacement needed to reach maximum thrust, in viewport pixels. */
    public static final double DEFAULT_THRUST_DISTANCE_PIXELS = 200;
    private final double thrustDistancePixels;
    private final Drag primary = new Drag();
    private final Drag secondary = new Drag();
    private MousePosition cursor;
    private float timeAcceleration = 1;
    private boolean increaseTimeWasDown;
    private boolean decreaseTimeWasDown;

    /** Uses the default viewport displacement for full thrust. */
    public PlayerControls() {
        this(DEFAULT_THRUST_DISTANCE_PIXELS);
    }

    /**
     * Configures the screen displacement required to reach the fixed thrust cap.
     *
     * @param thrustDistancePixels positive, finite displacement in viewport pixels
     */
    public PlayerControls(double thrustDistancePixels) {
        if (!Double.isFinite(thrustDistancePixels) || thrustDistancePixels <= 0) {
            throw new IllegalArgumentException("Thrust distance must be positive and finite");
        }
        this.thrustDistancePixels = thrustDistancePixels;
    }

    /** {@inheritDoc} The thrust fallback covers the entire viewport. */
    @Override
    public boolean hitFallback(double x, double y) {
        return true;
    }

    /** {@inheritDoc} Primary thrust is centered and secondary thrust uses a ship-local offset. */
    @Override
    public boolean acceptsButton(MouseButton button) {
        return button == MouseButton.PRIMARY || button == MouseButton.SECONDARY;
    }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        drag(button).start(position);
    }

    /** {@inheritDoc} Unavailable coordinates clear the anchor and suspend thrust until a valid sample arrives. */
    @Override
    public void mouseDragged(MouseButton button, MousePosition position) {
        cursor = position;
        Drag drag = drag(button);
        if (!position.screenKnown() || !position.worldKnown()) {
            drag.start(null);
        } else if (drag.anchor == null) {
            drag.start(position);
        }
    }

    /** {@inheritDoc} Clears the button's anchor and its off-center force attachment. */
    @Override
    public void mouseReleased(MouseButton button) {
        drag(button).start(null);
    }

    /** {@inheritDoc} When both thrust buttons are captured, the secondary drag takes priority. */
    @Override
    public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip) {
        if (cursor == null || !cursor.screenKnown() || !cursor.worldKnown()) return SpaceShipIntent.NONE;
        if (secondary.anchor != null && secondary.localOffset == null) {
            Vec2 click = new Vec2(secondary.anchor.worldX(), secondary.anchor.worldY());
            secondary.localOffset = currentShip.getHeading().inverseRotate(VectorMath.subtract(click, currentShip.getPositionView()));
        }

        // Secondary wins while both are held; each routed button keeps its own anchor.
        Drag drag = secondary.anchor != null ? secondary : primary;
        if (drag.anchor == null) return SpaceShipIntent.NONE;

        double dx = cursor.screenX() - drag.anchor.screenX();
        double dy = drag.anchor.screenY() - cursor.screenY();
        double distance = Math.hypot(dx, dy);
        if (distance == 0) return SpaceShipIntent.NONE;
        double magnitude = MAX_THRUST_NEWTONS * Math.min(distance / thrustDistancePixels, 1);
        Vec2 offset = drag.localOffset == null ? new Vec2(0, 0) : drag.localOffset;
        return new SpaceShipIntent(new Vec2(dx / distance * magnitude, dy / distance * magnitude), offset);
    }

    private Drag drag(MouseButton button) {
        return button == MouseButton.SECONDARY ? secondary : primary;
    }

    private static final class Drag {
        private MousePosition anchor;
        private Vec2 localOffset;

        private void start(MousePosition position) {
            anchor = position;
            localOffset = null;
        }
    }

    /** {@inheritDoc} Each bracket press changes the rate by one, with no repeat while held. */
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
