package com.angellight.spacegame.client.input;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.spacegame.network.ComponentAssignmentPacket;

/** Maps flight keys to signed translation and rotation controls in starter component order. */
public final class ThrustControls {
    public double[] read(KeyboardState keyboard) {
        double[] settings = new double[ComponentAssignmentPacket.CONTROL_COUNT];
        if (keyboard.isDown(KeyboardKey.SHIFT) || keyboard.isDown(KeyboardKey.CONTROL)) return settings;
        settings[0] = axis(keyboard, KeyboardKey.D, KeyboardKey.A);
        settings[1] = axis(keyboard, KeyboardKey.W, KeyboardKey.S);
        settings[2] = axis(keyboard, KeyboardKey.E, KeyboardKey.Q);
        double pitch = axis(keyboard, KeyboardKey.I, KeyboardKey.K);
        double yaw = axis(keyboard, KeyboardKey.J, KeyboardKey.L);
        double roll = axis(keyboard, KeyboardKey.U, KeyboardKey.O);
        settings[3] = pitch;
        settings[4] = -pitch;
        settings[5] = yaw;
        settings[6] = -yaw;
        settings[7] = roll;
        settings[8] = -roll;
        return settings;
    }

    private static double axis(KeyboardState keyboard, KeyboardKey positive, KeyboardKey negative) {
        return (keyboard.isDown(positive) ? 1 : 0) - (keyboard.isDown(negative) ? 1 : 0);
    }
}
