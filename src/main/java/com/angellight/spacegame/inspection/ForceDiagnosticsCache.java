package com.angellight.spacegame.inspection;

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

    void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            invalidate();
        }
        this.enabled = enabled;
    }

    boolean isEnabled() { return enabled; }
    double getRefreshHz() { return refreshHz; }
    long getCalculations() { return calculations; }
    long getLastCalculationNanos() { return lastCalculationNanos; }

    void setRefreshHz(double hz) {
        if (!Double.isFinite(hz) || hz < 0.1 || hz > 60) {
            throw new IllegalArgumentException("Diagnostic refresh must be between 0.1 and 60 Hz");
        }
        refreshHz = hz;
        periodNanos = Math.round(1e9 / hz);
        invalidate();
    }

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
