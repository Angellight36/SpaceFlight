package com.angellight.spacegame.serialization;

/**
 * A value that supplies a reusable codec for its serialization type.
 *
 * @param <T> Java type represented by the codec or load operation
 */
public interface CodecBacked<T> {
    /** {@return the codec for this object's concrete supported serialization type} */
    SerializationCodec<T> getCodec();
}
