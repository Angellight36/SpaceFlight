package com.angellight.spacegame.network;

/** Identifies the supported categories of SpaceFlight packets. */
public enum PacketType {
    SHIP_INTENT,
    TIME_ACCELERATION,
    PLAYER_ASSIGNMENT,
    WORLD_SNAPSHOT,
    PING,
    PONG,
    RESPAWN_REQUEST,
    HANDSHAKE_CHALLENGE,
    HANDSHAKE_RESPONSE,
    FIRE_PROJECTILE
}
