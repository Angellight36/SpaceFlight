package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.CodecBacked;

/**
 * A codec-backed message with an explicit packet type.
 *
 * @param <T> concrete packet type decoded by the packet's codec
 */
public interface Packet<T> extends CodecBacked<T> {
    /**
     * Identifies the kind of message represented by this packet.
     *
     * @return wire message identifier used to select the codec
     */
    PacketType getType();
}
