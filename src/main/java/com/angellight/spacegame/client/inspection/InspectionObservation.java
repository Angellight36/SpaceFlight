package com.angellight.spacegame.client.inspection;

import java.util.Objects;
import java.util.function.Supplier;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.client.ui.UIComponent;

/** Captures one immutable inspection observation for all consumers in a paint. */
public final class InspectionObservation implements UIComponent, Supplier<EntitySnapshot> {
    private final Supplier<EntitySnapshot> source;
    private EntitySnapshot captured;

    /**
     * Uses the given source to select one observation per paint.
     *
     * @param source source of the current immutable observation, which may return null
     */
    public InspectionObservation(Supplier<EntitySnapshot> source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /** Captures the current observation once for the next drawing passes. */
    @Override
    public void prepareFrame() {
        captured = source.get();
    }

    /** Returns the captured observation, or null if none was available or no frame has been prepared. */
    @Override
    public EntitySnapshot get() {
        return captured;
    }
}
