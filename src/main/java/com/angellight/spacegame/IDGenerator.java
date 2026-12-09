package com.angellight.spacegame;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** One persistent ID allocation sequence; IDs are never recycled and reads do not allocate. */
public final class IDGenerator implements Storable<IDGenerator> {
    private static final Codec CODEC = new Codec();

    private long nextID;
    private boolean owned;

    /** Creates a fresh persistent-ID sequence. */
    public IDGenerator() { }

    /**
     * Issues the next ID in this sequence, never recycling a previously issued value.
     *
     * @return newly issued persistent ID
     * @throws IllegalStateException if the ID sequence has reached its representable limit
     */
    public synchronized long nextID() {
        if (nextID == Long.MAX_VALUE) {
            throw new IllegalStateException("Persistent object ID sequence exhausted");
        }
        return nextID++;
    }

    /** {@return the next ID to issue, including IDs issued to discarded objects} */
    public synchronized long getCurrentCount() {
        return nextID;
    }

    /**
     * Validates a restored identity against this load's already reserved watermark without allocating.
     *
     * @param id previously issued ID to validate against the reserved watermark
     * @return the supplied ID after validation
     * @throws IllegalArgumentException if the ID is negative or at or beyond the watermark
     */
    public synchronized long requireIssued(long id) {
        if (id < 0 || id >= nextID) {
            throw new IllegalArgumentException("Restored ID " + id + " is outside allocator watermark " + nextID);
        }
        return id;
    }

    @Override
    public SerializationCodec<IDGenerator> getCodec() {
        return CODEC;
    }

    /** Stores the allocator watermark and reconstructs an independent, unclaimed generator. */
    public static final class Codec implements SerializationCodec<IDGenerator> {
        @Override
        public SerializationBuffer serialize(IDGenerator generator) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("NextID", generator.getCurrentCount());
            return data;
        }

        @Override
        public IDGenerator deserialize(DataNode data) {
            long next = data.get("NextID").asLong();
            if (next < 0) {
                throw new IllegalArgumentException("Allocator watermark must be nonnegative");
            }
            IDGenerator generator = new IDGenerator();
            generator.nextID = next;
            return generator;
        }
    }

    /** Claims this generator for one GameState; a second owner is rejected. */
    synchronized void claim() {
        if (owned) {
            throw new IllegalArgumentException("IDGenerator is already owned by another GameState");
        }
        owned = true;
    }
}
