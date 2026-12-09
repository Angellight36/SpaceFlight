package com.angellight.spacegame.serialization;

/**
 * Converts one supported type to and from the custom serialization tree. Implementations can be reused across independent loads.
 *
 * @param <T> Java type represented by the codec or load operation
 */
public interface SerializationCodec<T> {
    /**
     * Writes an object's fields into a new buffer.
     *
     * @param object object whose serialized state or identity is being recorded
     * @return new buffer containing the object's serialized fields
     */
    SerializationBuffer serialize(T object);

    /**
     * Reconstructs an object from its own node, using the node's load context for nested values and references.
     *
     * @param data serialized node containing the fields for this operation
     * @return decoded object of the codec's declared type
     */
    T deserialize(DataNode data);
}
