package com.angellight.spacegame.network;

/** Identifies the supported categories of SpaceFlight packets. */
public enum PacketType {
    CONSTRUCTION_REQUEST,
    CONSTRUCTION_SESSION,
    CONSTRUCTION_RESULT,
    /** Server assignment of independently controlled construction components. */
    COMPONENT_ASSIGNMENT,
    /** Client request to change a force component's throttle. */
    COMPONENT_CONTROL,
    /** Client request to change the rate of simulated time. */
    TIME_ACCELERATION,
    /** Server message assigning a player and spacecraft to the client. */
    PLAYER_ASSIGNMENT,
    /** Authoritative celestial world publication. */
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
    FIRE_PROJECTILE
}
