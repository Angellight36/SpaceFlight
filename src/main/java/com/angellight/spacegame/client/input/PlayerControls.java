package com.angellight.spacegame.client.input;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.MousePosition;

/** Interprets a captured screen-space drag as a world heading and thrust request. */
public final class PlayerControls implements SpaceShipControls, InteractiveUIComponent {
    /** Maximum magnitude of forward thrust, in newtons. */
    public static final double MAX_THRUST_NEWTONS = SpaceShip.MAX_THRUST_NEWTONS;
    /** Default screen displacement needed to reach maximum thrust. */
    public static final double DEFAULT_THRUST_DISTANCE_PIXELS = 200;
    /** Small pointer movement ignored while the player establishes a direction. */
    public static final double DEFAULT_DEAD_ZONE_PIXELS = 4;
    private static final Color INDICATOR_COLOR = new Color(255, 210, 32, 220);
    private final double thrustDistancePixels;
    private final double deadZonePixels;
    private final Camera camera;
    private MouseButton capturedButton;
    private MousePosition capturePosition;
    private MousePosition cursor;
    private double captureCameraOrientation;
    private float timeAcceleration = 1;
    private boolean increaseTimeWasDown;
    private boolean decreaseTimeWasDown;

    /** Uses the default viewport displacement and dead zone. */
    public PlayerControls() {
        this(DEFAULT_THRUST_DISTANCE_PIXELS, DEFAULT_DEAD_ZONE_PIXELS, null);
    }

    /**
     * Creates controls that rotate screen gestures through the supplied camera.
     *
     * @param camera client camera used to convert screen gestures to universe directions
     * @throws IllegalArgumentException if the full-thrust distance or dead zone is outside its finite supported
     *     range
     */
    public PlayerControls(Camera camera) {
        this(DEFAULT_THRUST_DISTANCE_PIXELS, DEFAULT_DEAD_ZONE_PIXELS, camera);
    }

    /**
     * Configures the screen displacement needed to reach maximum thrust.
     *
     * @param thrustDistancePixels positive pointer displacement in viewport pixels that requests full thrust
     * @throws IllegalArgumentException if the full-thrust distance or dead zone is outside its finite supported
     *     range
     */
    public PlayerControls(double thrustDistancePixels) {
        this(thrustDistancePixels, DEFAULT_DEAD_ZONE_PIXELS, null);
    }

    /**
     * Retains the earlier constructor while using the standard dead zone.
     *
     * @param thrustDistancePixels positive pointer displacement in viewport pixels that requests full thrust
     * @param camera client camera used to convert screen gestures to universe directions
     * @throws IllegalArgumentException if the full-thrust distance or dead zone is outside its finite supported
     *     range
     */
    public PlayerControls(double thrustDistancePixels, Camera camera) {
        this(thrustDistancePixels, DEFAULT_DEAD_ZONE_PIXELS, camera);
    }

    /**
     * Configures screen-space thrust distance and the pointer dead zone.
     *
     * @param thrustDistancePixels positive pointer displacement in viewport pixels that requests full thrust
     * @param deadZonePixels pointer displacement in viewport pixels ignored before commanding thrust, smaller than
     *     the full-thrust distance
     * @param camera client camera used to convert screen gestures to universe directions
     * @throws IllegalArgumentException if the full-thrust distance or dead zone is outside its finite supported
     *     range
     */
    public PlayerControls(double thrustDistancePixels, double deadZonePixels, Camera camera) {
        if (!Double.isFinite(thrustDistancePixels) || thrustDistancePixels <= 0) {
            throw new IllegalArgumentException("Thrust distance must be positive and finite");
        }
        if (!Double.isFinite(deadZonePixels) || deadZonePixels < 0 || deadZonePixels >= thrustDistancePixels) {
            throw new IllegalArgumentException("Dead zone must be finite, nonnegative, and smaller than the thrust distance");
        }
        this.thrustDistancePixels = thrustDistancePixels;
        this.deadZonePixels = deadZonePixels;
        this.camera = camera;
    }

    /** {@inheritDoc} The thrust fallback covers the entire viewport. */
    @Override
    public boolean hitFallback(double x, double y) {
        return true;
    }

    /** {@inheritDoc} Either mouse button may start the single active flight gesture. */
    @Override
    public boolean acceptsButton(MouseButton button) {
        return button == MouseButton.PRIMARY || button == MouseButton.SECONDARY;
    }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        if (capturedButton != null || !position.screenKnown()) {
            return;
        }
        cursor = position;
        capturedButton = button;
        capturePosition = position;
        captureCameraOrientation = camera == null ? 0 : camera.getOrientationRadians();
    }

    /** {@inheritDoc} A missing cursor sample suspends output without changing the original capture point. */
    @Override
    public void mouseDragged(MouseButton button, MousePosition position) {
        if (button != capturedButton) {
            return;
        }
        cursor = position;
    }

    /** {@inheritDoc} Releasing the owning button clears the complete flight request. */
    @Override
    public void mouseReleased(MouseButton button) {
        if (button != capturedButton) {
            return;
        }
        capturedButton = null;
        capturePosition = null;
        captureCameraOrientation = 0;
    }

    /** {@inheritDoc} The ship view is deliberately not used to form the captured gesture. */
    @Override
    public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip) {
        if (capturePosition == null || cursor == null || !capturePosition.screenKnown() || !cursor.screenKnown()) {
            return SpaceShipIntent.NONE;
        }

        double screenX = cursor.screenX() - capturePosition.screenX();
        double screenYUp = capturePosition.screenY() - cursor.screenY();
        double distance = Math.hypot(screenX, screenYUp);
        if (!Double.isFinite(distance) || distance <= deadZonePixels) {
            return SpaceShipIntent.NONE;
        }

        double power = Math.min(1, distance / thrustDistancePixels);
        double cosine = Math.cos(captureCameraOrientation);
        double sine = Math.sin(captureCameraOrientation);
        double worldX = Math.fma(screenX, cosine, -screenYUp * sine);
        double worldY = Math.fma(screenX, sine, screenYUp * cosine);
        return new SpaceShipIntent(power, Math.atan2(worldY, worldX));
    }

    /** Draws a capped indicator whose direction and length match the requested heading and power. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (capturePosition == null || cursor == null || !capturePosition.screenKnown() || !cursor.screenKnown()) {
            return;
        }
        double dx = cursor.screenX() - capturePosition.screenX();
        double dyUp = capturePosition.screenY() - cursor.screenY();
        double distance = Math.hypot(dx, dyUp);
        double power = distance <= deadZonePixels ? 0 : Math.min(1, distance / thrustDistancePixels);
        int startX = (int) Math.round(capturePosition.screenX());
        int startY = (int) Math.round(capturePosition.screenY());
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setColor(INDICATOR_COLOR);
            drawing.setStroke(new BasicStroke(2));
            drawing.drawOval(startX - 4, startY - 4, 8, 8);
            if (power == 0 || distance == 0) {
                return;
            }
            double gestureHeading = Math.atan2(dyUp, dx) + captureCameraOrientation;
            double currentCameraOrientation = camera == null ? 0 : camera.getOrientationRadians();
            double screenHeading = gestureHeading - currentCameraOrientation;
            double indicatorLength = thrustDistancePixels * power;
            double unitX = Math.cos(screenHeading);
            double unitY = -Math.sin(screenHeading);
            int endX = (int) Math.round(startX + unitX * indicatorLength);
            int endY = (int) Math.round(startY + unitY * indicatorLength);
            drawing.drawLine(startX, startY, endX, endY);
            double arrowAngle = Math.atan2(unitY, unitX);
            double arrowSize = 8;
            drawing.drawLine(endX, endY, (int) Math.round(endX - arrowSize * Math.cos(arrowAngle - 0.45)), (int) Math.round(endY - arrowSize * Math.sin(arrowAngle - 0.45)));
            drawing.drawLine(endX, endY, (int) Math.round(endX - arrowSize * Math.cos(arrowAngle + 0.45)), (int) Math.round(endY - arrowSize * Math.sin(arrowAngle + 0.45)));
        } finally {
            drawing.dispose();
        }
    }

    /** {@return the configured full-thrust distance in viewport pixels} */
    public double getThrustDistancePixels() { return thrustDistancePixels; }

    /** {@return the configured gesture dead zone in viewport pixels} */
    public double getDeadZonePixels() { return deadZonePixels; }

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
