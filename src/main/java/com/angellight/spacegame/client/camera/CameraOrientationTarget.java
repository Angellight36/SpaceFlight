package com.angellight.spacegame.client.camera;

/** Supplies a live inertial orientation that the client camera may independently track. */
public interface CameraOrientationTarget {
    /** {@return the target's universe-aligned orientation in radians} */
    double getCameraOrientationRadians();

}
