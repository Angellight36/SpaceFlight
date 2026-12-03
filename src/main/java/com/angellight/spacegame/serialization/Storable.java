package com.angellight.spacegame.serialization;

/** A value whose own reusable codec defines its persistent representation. */
public interface Storable<T> {
    /** Returns the codec for this object's concrete supported serialization type. */
    SerializationCodec<T> getCodec();
}
