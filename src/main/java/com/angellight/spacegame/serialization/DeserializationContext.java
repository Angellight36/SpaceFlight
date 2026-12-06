package com.angellight.spacegame.serialization;

import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** One load's identity table. Objects from separate loads never share this table. */
public final class DeserializationContext {
    private final Map<Long, Object> objects = new HashMap<>();
    private final Set<Long> ownedObjects = new HashSet<>();
    private final Map<Class<?>, Object> services = new HashMap<>();

    /** Associates one explicitly supplied load service without coupling the parser to game types. */
    public <T> void setService(Class<T> type, T service) {
        java.util.Objects.requireNonNull(type, "type");
        java.util.Objects.requireNonNull(service, "service");
        if (services.putIfAbsent(type, service) != null) {
            throw new IllegalArgumentException("Load service already set: " + type.getName());
        }
    }

    /** Returns a service previously supplied for this load. */
    public <T> T requireService(Class<T> type) {
        Object service = services.get(type);
        if (service == null) {
            throw new IllegalArgumentException("Missing load service: " + type.getName());
        }
        return type.cast(service);
    }

    /** Rejects multiple entity owners for one independently defined component. */
    public void claimOwnership(long id) {
        if (!ownedObjects.add(id)) {
            throw new IllegalArgumentException("Persistent ID has multiple owners: " + id);
        }
    }

    /** Defines exactly one object for an ID in this load. */
    public <T> T define(long id, T object) {
        if (id < 0 || object == null) {
            throw new IllegalArgumentException("Persistent ID and object must be valid: " + id);
        }
        if (objects.putIfAbsent(id, object) != null) {
            throw new IllegalArgumentException("Duplicate persistent ID: " + id);
        }
        return object;
    }

    /** Resolves an already-defined object and verifies its expected type. */
    public <T> T require(long id, Class<T> type) {
        Object object = objects.get(id);
        if (object == null) {
            throw new IllegalArgumentException("Unknown persistent ID: " + id);
        }
        if (!type.isInstance(object)) {
            throw new IllegalArgumentException("Persistent ID " + id + " is not a " + type.getSimpleName());
        }
        return type.cast(object);
    }
}
