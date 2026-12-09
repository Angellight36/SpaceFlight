package com.angellight.spacegame.network;

/** Marks a packet type clients are permitted to send to the server. */
public interface GameplayPacket<T> extends Packet<T> {
}
