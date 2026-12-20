package com.angellight.spacegame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** Ordered, identity-based membership for objects of one declared runtime type. */
public class Registry<T> implements Iterable<T> {
    private final Class<T> type;
    private final List<T> members = new ArrayList<>();
    private final IdentityHashMap<T, Boolean> membership = new IdentityHashMap<>();
    private long revision;

    /** Creates an empty registry that checks every member against the declared type. */
    public Registry(Class<T> type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    /** Returns whether the supplied object is a valid member of this registry. */
    public boolean isCompatible(Object object) {
        return object != null && type.isInstance(object);
    }

    /** Rejects a null object or one that is not an instance of this registry's type. */
    public void requireCompatible(Object object) {
        if (!isCompatible(object)) {
            throw new IllegalArgumentException("Registry for " + type.getSimpleName() + " cannot contain " + (object == null ? "null" : object.getClass().getName()));
        }
    }

    /** Adds one compatible object if that same object is not already registered. */
    public void add(T object) {
        requireCompatible(object);
        if (membership.put(object, Boolean.TRUE) != null) {
            return;
        }
        members.add(object);
        revision++;
    }

    /** Checks runtime compatibility and registers the object without an unchecked cast. */
    public void addChecked(Object object) {
        requireCompatible(object);
        add(type.cast(object));
    }

    /** Removes the exact object instance if present. */
    public void remove(T object) {
        for (int index = 0; index < members.size(); index++) {
            if (members.get(index) == object) {
                members.remove(index);
                membership.remove(object);
                revision++;
                return;
            }
        }
    }

    /** Returns whether this exact object instance is registered. */
    public boolean contains(T object) {
        return membership.containsKey(object);
    }

    /** {@return the membership revision, changed only by an insertion or removal} */
    public long getRevision() {
        return revision;
    }

    /** {@return the number of registered object instances} */
    public int size() {
        return members.size();
    }

    /** Returns the registered object at the specified iteration position. */
    public T get(int index) {
        return members.get(index);
    }

    @Override
    public Iterator<T> iterator() {
        return Collections.unmodifiableList(members).iterator();
    }
}
