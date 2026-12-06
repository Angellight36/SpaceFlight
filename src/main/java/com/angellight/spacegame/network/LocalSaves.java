package com.angellight.spacegame.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import com.angellight.spacegame.serialization.SaveStorage;

/** Desktop-only save requests delivered directly to the locally hosted server. */
public final class LocalSaves implements AutoCloseable {
    private final ServerLoop server;
    private final ClientLoop client;
    private final SaveStorage storage;

    public LocalSaves(ServerLoop server, ClientLoop client, SaveStorage storage) {
        this.server = Objects.requireNonNull(server, "server");
        this.client = Objects.requireNonNull(client, "client");
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    /** Returns the save directory displayed by the desktop panel. */
    public Path getDirectory() { return storage.getSaveDirectory(); }

    /** Lists available files without accessing the live game state. */
    public List<String> listSaves() throws IOException { return storage.listSaves(); }

    /** Saves the authoritative state at a server tick boundary. */
    public CompletableFuture<Void> save(String filename, boolean overwrite) {
        return server.enqueueLocal(storage, filename, overwrite ? ServerLoop.LocalOperation.OVERWRITE : ServerLoop.LocalOperation.SAVE);
    }

    /** Queues a load and holds outgoing gameplay until the server resolves it. Call on the desktop thread. */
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
