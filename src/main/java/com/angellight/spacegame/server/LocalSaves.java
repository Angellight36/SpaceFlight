package com.angellight.spacegame.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.serialization.SaveStorage;

/** Desktop-only save requests delivered directly to the locally hosted server. */
public final class LocalSaves implements AutoCloseable {
    private final ServerLoop server;
    private final ClientLoop client;
    private final SaveStorage storage;

    /**
     * Connects the desktop save UI to the in-process server's operation queue.
     *
     * @param server in-process server that owns the state and processes save or load operations
     * @param client desktop client whose gameplay is suspended during a load
     * @param storage file storage used by the server for local save operations
     */
    public LocalSaves(ServerLoop server, ClientLoop client, SaveStorage storage) {
        this.server = Objects.requireNonNull(server, "server");
        this.client = Objects.requireNonNull(client, "client");
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    /** {@return the save directory displayed by the desktop panel} */
    public Path getDirectory() { return storage.getSaveDirectory(); }

    /**
     * Lists available files without accessing the live game state.
     *
     * @return sorted names of eligible save files
     * @throws IOException if listing the save directory fails
     */
    public List<String> listSaves() throws IOException { return storage.listSaves(); }

    /**
     * Saves the authoritative state at a server tick boundary.
     *
     * @param filename single save filename passed to the local storage
     * @param overwrite whether a save may replace an existing file with that name
     * @return future completed when server-side storage finishes, exceptionally if saving fails
     */
    public CompletableFuture<Void> save(String filename, boolean overwrite) {
        return server.enqueueLocal(storage, filename, overwrite ? ServerLoop.LocalOperation.OVERWRITE : ServerLoop.LocalOperation.SAVE);
    }

    /**
     * Queues a load and holds outgoing gameplay until the server resolves it. Call on the desktop thread.
     *
     * @param filename single save filename passed to the local storage
     * @return future completed after the server replaces its state, exceptionally if loading fails
     */
    public CompletableFuture<Void> load(String filename) {
        CompletableFuture<Void> result = server.enqueueLocal(storage, filename, ServerLoop.LocalOperation.LOAD);
        client.suspendGameplayUntil(result);
        return result;
    }

    /** Rejects new operations and resolves pending requests if the server stops. */
    @Override
    public void close() {
        server.closeLocalCommands();
    }
}
