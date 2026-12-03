package com.angellight.spacegame.serialization;

/** Converts one supported type to and from the custom serialization tree. Implementations can be reused across independent loads. */
public interface SerializationCodec<T> {
    /** Writes an object's fields into a new buffer. */
    SerializationBuffer serialize(T object);

    /** Reconstructs an object from its own node, using the node's load context for nested values and references. */
    T deserialize(DataNode data);
}
