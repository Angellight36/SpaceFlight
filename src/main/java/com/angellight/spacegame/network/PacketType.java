package com.angellight.spacegame.network;

/** Identifies the supported categories of SpaceFlight packets. */
public enum PacketType {
    /** Client control command for a spacecraft assignment. */
    SHIP_INTENT,
    /** Client request to change the rate of simulated time. */
    TIME_ACCELERATION,
    /** Server message assigning a player and spacecraft to the client. */
    PLAYER_ASSIGNMENT,
    /** Authoritative entity publication with optional command acknowledgments. */
    WORLD_SNAPSHOT,
    /** Request used to measure round-trip latency. */
    PING,
    /** Response to a latency request. */
    PONG,
    /** Client request to replace the currently assigned wreck. */
    RESPAWN_REQUEST,
    /** Server challenge for application protocol verification. */
    HANDSHAKE_CHALLENGE,
    /** Client response carrying its version and the echoed challenge. */
    HANDSHAKE_RESPONSE,
    /** Client request to fire the assigned ship's weapon. */
    FIRE_PROJECTILE,
    /** Client request to start or stop a local development diagnostic recording. */
    DIAGNOSTIC_CAPTURE,
    /** Server acknowledgement of a diagnostic recording request. */
    DIAGNOSTIC_CAPTURE_STATUS
}
