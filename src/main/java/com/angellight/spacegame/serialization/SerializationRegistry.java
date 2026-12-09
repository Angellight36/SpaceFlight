package com.angellight.spacegame.serialization;

import java.util.HashMap;
import java.util.Map;

/** Explicit registry of codecs; no reflection or implicit object conversion is used. */
public class SerializationRegistry {
    private final Map<Class<?>, SerializationCodec<?>> codecs = new HashMap<>();

    /**
     * Registers a codec for a supported type, rejecting accidental replacement.
     *
     * @param <T> Java type represented by the codec or load operation
     * @param type runtime class used for codec lookup and type checking
     * @param codec encoder and decoder for the registered value type
     */
    public <T> void register(Class<T> type, SerializationCodec<T> codec) {
        java.util.Objects.requireNonNull(type, "type");
        java.util.Objects.requireNonNull(codec, "codec");
        if (codecs.putIfAbsent(type, codec) != null) {
            throw new IllegalArgumentException("Codec already registered for " + type.getName());
        }
    }

    /**
     * Binds a parsed root to this registry and starts a fresh identity context for one load.
     *
     * @param data serialized node containing the fields for this operation
     * @return root node associated with this registry and a new load context
     */
    public DataNode bind(DataNode data) {
        java.util.Objects.requireNonNull(data, "data");
        return data.forNewLoad(this);
    }

    /**
     * Returns the registered codec for inspection; registration maintains the class-to-codec type association.
     *
     * @param type runtime class used for codec lookup and type checking
     * @return the registered codec for inspection; registration maintains the class-to-codec type association
     * @throws IllegalArgumentException if the requested type has no registered codec
     */
    public SerializationCodec<?> getCodec(Class<?> type) {
        SerializationCodec<?> codec = codecs.get(type);
        if (codec == null) {
            throw new IllegalArgumentException("No codec for " + type.getName());
        }
        return codec;
    }

    /**
     * Reconstructs a typed object; an unbound node starts a fresh load, while nested calls share its context.
     *
     * @param <T> Java type represented by the codec or load operation
     * @param type runtime class used for codec lookup and type checking
     * @param data serialized node containing the fields for this operation
     * @return decoded value of the requested type, using the node's load context when present
     */
    public <T> T deserialize(Class<T> type, DataNode data) {
        SerializationCodec<?> codec = getCodec(type);

        DataNode bound = data.withRegistry(this);
        return type.cast(codec.deserialize(bound));
    }
}
