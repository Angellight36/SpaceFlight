package com.angellight.spacegame.client.inspection;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.InspectionSnapshot;

/** EDT-owned optional, wall-clock-throttled cache; disabling it performs no diagnostic gravity calculations. */
final class ForceDiagnosticsCache {
    private final LongSupplier clock;
    private boolean enabled;
    private double refreshHz = 10;
    private long periodNanos = 100_000_000;
    private long computedAt;
    private long calculations;
    private long lastCalculationNanos;
    private List<EntitySnapshot> computedPublication;
    private ForceBreakdownSnapshot cached;

    ForceDiagnosticsCache() {
        this(new NanoClock());
    }

    ForceDiagnosticsCache(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Enables or disables detailed force reconstruction and invalidates the cached result on change. */
    void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            invalidate();
        }
        this.enabled = enabled;
    }

    /** Returns whether detailed force reconstruction is enabled. */
    boolean isEnabled() { return enabled; }
    /** Returns the maximum diagnostic refresh frequency in hertz. */
    double getRefreshHz() { return refreshHz; }
    /** Returns the number of diagnostic reconstructions completed. */
    long getCalculations() { return calculations; }
    /** Returns the most recent reconstruction's elapsed wall-clock time in nanoseconds. */
    long getLastCalculationNanos() { return lastCalculationNanos; }

    /** Sets the wall-clock refresh limit from 0.1 to 60 Hz and invalidates the cached result. */
    void setRefreshHz(double hz) {
        if (!Double.isFinite(hz) || hz < 0.1 || hz > 60) {
            throw new IllegalArgumentException("Diagnostic refresh must be between 0.1 and 60 Hz");
        }
        refreshHz = hz;
        periodNanos = Math.round(1e9 / hz);
        invalidate();
    }

    /**
     * Returns an optional cached breakdown for the selected publication and reference. When enabled,
     * recalculates on selection changes or after the configured interval for a new publication.
     */
    Optional<ForceBreakdownSnapshot> get(List<EntitySnapshot> publication, EntitySnapshot selected) {
        if (!enabled || selected == null) {
            return Optional.empty();
        }
        Optional<EntityIdentity> reference = selected.component(InspectionSnapshot.class).orElseThrow().reference().map(BodyReference::identity);
        boolean sameSelection = cached != null && cached.observed().id() == selected.identity().id() && cached.reference().equals(reference);
        long now = clock.getAsLong();
        if (sameSelection && (publication == computedPublication || now - computedAt < periodNanos)) {
            return Optional.of(cached);
        }
        long start = System.nanoTime();
        cached = ForceDiagnostics.calculate(publication, selected);
        lastCalculationNanos = System.nanoTime() - start;
        computedPublication = publication;
        computedAt = now;
        calculations++;
        return Optional.of(cached);
    }

    /** Drops a result while preserving diagnostic preferences. */
    void invalidate() {
        cached = null;
        computedPublication = null;
    }

    private static final class NanoClock implements LongSupplier {
        @Override public long getAsLong() { return System.nanoTime(); }
    }
}
