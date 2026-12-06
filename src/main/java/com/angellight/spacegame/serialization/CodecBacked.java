package com.angellight.spacegame.serialization;

/** A value that supplies a reusable codec for its serialization type. */
public interface CodecBacked<T> {
    /** Returns the codec for this object's concrete supported serialization type. */
    SerializationCodec<T> getCodec();
}
