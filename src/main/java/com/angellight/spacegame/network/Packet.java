package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.CodecBacked;

/** A codec-backed message with an explicit packet type. */
public interface Packet<T> extends CodecBacked<T> {
    /** Identifies the kind of message represented by this packet. */
    PacketType getType();
}
