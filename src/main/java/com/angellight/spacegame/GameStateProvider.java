package com.angellight.spacegame;

import java.util.Objects;

/** Holds one running game's state and counts replacements. Access it on the owning thread. */
public final class GameStateProvider {
    private GameState currentGameState;
    private long revision;

    public GameStateProvider(GameState initialState) {
        currentGameState = Objects.requireNonNull(initialState, "initialState");
    }

    /** Returns the active authoritative state. */
    public GameState getCurrentGameState() {
        return currentGameState;
    }

    /** Returns the number of state replacements since startup. */
    public long getRevision() {
        return revision;
    }

    /** Installs a validated state at its owner's replacement boundary. */
    void setCurrentGameState(GameState state) {
        if (state == currentGameState) {
            return;
        }
        currentGameState = Objects.requireNonNull(state, "state");
        revision++;
    }
}
