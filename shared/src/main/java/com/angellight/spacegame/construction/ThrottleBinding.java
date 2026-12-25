package com.angellight.spacegame.construction;

/** A thruster's persistent assignment to one signed input channel. */
public record ThrottleBinding(Channel channel, int polarity) {
    /** The six independent keyboard channels. Names identify keys and do not prescribe physical axes. */
    public enum Channel { DA, WS, EQ, IK, JL, UO }

    public ThrottleBinding {
        if (channel == null || Math.abs(polarity) != 1)
            throw new IllegalArgumentException("A binding needs a channel and polarity of +1 or -1");
    }
}
