package com.angellight.spacegame.client.camera;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.MousePosition;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Controls free movement, tracking and camera rotation independently of simulation time. */
public final class CameraControls implements InteractiveUIComponent {
    private final Camera camera;
    private final Quaternion start = new Quaternion();
    private MousePosition anchor;
    private boolean modifier, toggle, next, previous;

    public CameraControls(Camera camera) { this.camera = camera; }
    public void preparePointerRouting(boolean control, boolean shift) { modifier = control; }
    @Override public boolean hitFallback(double x, double y) { return modifier; }
    @Override public boolean acceptsButton(MouseButton button) { return modifier && button == MouseButton.PRIMARY; }
    @Override public void mousePressed(MouseButton button, MousePosition position) {
        anchor = position;
        camera.getOrientation(start);
    }
    @Override public void mouseDragged(MouseButton button, MousePosition position) {
        if (anchor == null || !position.screenKnown()) return;
        Quaternion delta = new Quaternion();
        Quaternion.fromRotationVector(new Vec3((position.screenY() - anchor.screenY()) * Math.PI / 360, (position.screenX() - anchor.screenX()) * Math.PI / 360, 0), delta);
        Quaternion.multiply(start, delta, delta);
        camera.setOrientation(delta);
    }
    @Override public void mouseReleased(MouseButton button) { anchor = null; }
    @Override public void cancelPointerInput() { anchor = null; }

    public void update(double seconds, KeyboardState keys, double wheel, boolean assigned) {
        camera.zoom(wheel);
        boolean t = keys.isDown(KeyboardKey.SPACE);
        boolean n = keys.isDown(KeyboardKey.TAB);
        boolean p = keys.isDown(KeyboardKey.BACK_SPACE);
        if (t && !toggle) camera.toggleFollow();
        if (n && !next) camera.cycle(1);
        if (p && !previous) camera.cycle(-1);
        toggle = t; next = n; previous = p;
        double x = axis(keys, KeyboardKey.RIGHT, KeyboardKey.LEFT);
        double y = axis(keys, KeyboardKey.UP, KeyboardKey.DOWN);
        double z = axis(keys, KeyboardKey.PAGE_UP, KeyboardKey.PAGE_DOWN);
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length > 0) {
            double amount = camera.distance() * seconds / length;
            camera.move(new Vec3(x * amount, y * amount, z * amount));
        }
    }

    private static int axis(KeyboardState keys, KeyboardKey positive, KeyboardKey negative) {
        return (keys.isDown(positive) ? 1 : 0) - (keys.isDown(negative) ? 1 : 0);
    }
}
