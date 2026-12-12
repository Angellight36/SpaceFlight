package com.angellight.spacegame;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.angellight.spacegame.physics.FrameHierarchy;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;

/** Resolves persistent identities to the live objects defined in one simulation. */
public final class IdentityRegistry {
    private final Map<ID, Identification> objects = new HashMap<>();

    /** Checks whether an object can be registered without changing the registry. */
    public void requireAvailable(Identification object) {
        Objects.requireNonNull(object, "object");
        Identification existing = objects.get(object.getID());
        if (existing != null && existing != object) {
            throw new IllegalArgumentException("Duplicate persistent ID: " + object.getID());
        }
    }

    /** Registers an identity once, allowing an idempotent registration of the same object. */
    public void register(Identification object) {
        Objects.requireNonNull(object, "object");
        requireAvailable(object);
        Identification existing = objects.putIfAbsent(object.getID(), object);
        if (existing != null && existing != object) {
            throw new IllegalArgumentException("Duplicate persistent ID: " + object.getID());
        }
    }

    /**
     * Removes the exact object and unlinks a leaf frame from its parent. Frames with children cannot be removed.
     * The owning lifecycle operation is responsible for removal from any other registries.
     */
    public boolean remove(Identification object) {
        Objects.requireNonNull(object, "object");
        if (objects.get(object.getID()) != object) {
            return false;
        }
        if (object instanceof ImmutableReferenceFrame frame) {
            FrameHierarchy.unlinkLeafForRemoval(frame, this);
        }
        objects.remove(object.getID());
        return true;
    }

    /** Returns the identified object, or null if the identity has not been registered. */
    public Identification get(ID id) {
        return objects.get(Objects.requireNonNull(id, "id"));
    }

    /** Returns the object only when its identity is registered with the requested type. */
    public <T> T get(ID id, Class<T> type) {
        Objects.requireNonNull(type, "type");
        Identification object = get(id);
        if (object == null || !type.isInstance(object)) {
            return null;
        }
        return type.cast(object);
    }

    /** Resolves a registered identity and rejects missing or incompatible objects. */
    public <T> T require(ID id, Class<T> type) {
        T object = get(id, type);
        if (object == null) {
            throw new IllegalArgumentException("Unknown or incompatible persistent ID " + id + " for " + type.getSimpleName());
        }
        return object;
    }
}
