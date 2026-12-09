package com.angellight.spacegame.serialization;

/**
 * A codec-backed value that supports persistent storage.
 *
 * @param <T> Java type represented by the codec or load operation
 */
public interface Storable<T> extends CodecBacked<T> { }
