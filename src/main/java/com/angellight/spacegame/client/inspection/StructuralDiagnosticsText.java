package com.angellight.spacegame.client.inspection;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Formatter;
import java.util.Locale;

import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.StructuralSnapshot;

/** Formats the published structural state and failure explanation for a selected entity. */
final class StructuralDiagnosticsText {
    private StructuralDiagnosticsText() { }

    /** Formats integrity, material strengths, stress history, impact estimates and operational state. */
    static String format(EntitySnapshot entity) {
        StructuralSnapshot structural = entity.component(StructuralSnapshot.class).orElse(null);
        try (var text = new Formatter(Locale.ROOT)) {
            text.format("%n%nSTRUCTURAL INTEGRITY%n");
            if (structural == null) {
                text.format("Not configured for this entity.%n");
                return text.toString();
            }
            text.format("Integrity %.4f / %.4f (%.2f%%)%n", structural.integrity(), structural.maximumIntegrity(), structural.integrityPercent());
            text.format("Yield %.6g Pa base / %.6g Pa current%n", structural.baseYieldStrengthPascals(), structural.effectiveYieldStrengthPascals());
            text.format("Ultimate %.6g Pa base / %.6g Pa current%n", structural.baseUltimateStrengthPascals(), structural.effectiveUltimateStrengthPascals());
            text.format("Accumulated stress %.6g / %.6g Pa%n", structural.accumulatedStressPascals(), structural.stressCapacityPascals());
            text.format("Current sustained stress %.6g Pa%n", structural.currentSustainedStressPascals());
            if (structural.lastImpactSimulationSeconds() >= 0) {
                text.format("Most recent impact %.6g N / %.6g Pa at %.6g s | source: %s (other body #%d)%n", structural.estimatedImpactForceNewtons(), structural.estimatedImpactStressPascals(), structural.lastImpactSimulationSeconds(), structural.lastImpactSource(), structural.lastImpactOtherBodyId());
            }
            else {
                text.format("Most recent impact: none%n");
            }
            if (structural.recentDamageSimulationSeconds() >= 0) {
                text.format("Most recent damage %.6g integrity points at %.6g s | source: %s (other body #%d)%n", structural.recentDamage(), structural.recentDamageSimulationSeconds(), structural.recentDamageSource(), structural.recentDamageOtherBodyId());
            }
            else {
                text.format("Most recent damage: none%n");
            }
            if (structural.failed()) {
                text.format("Original failure: %s by %s at %.6g s (other body #%d)%n", structural.catastrophicFailure() ? "catastrophic" : "integrity depletion", structural.failureSource(), structural.failureSimulationSeconds(), structural.failureOtherBodyId());
                if (structural.lastImpactSimulationSeconds() > structural.failureSimulationSeconds()) {
                    text.format("Later impact on failed wreck at %.6g s | source: %s (other body #%d)%n", structural.lastImpactSimulationSeconds(), structural.lastImpactSource(), structural.lastImpactOtherBodyId());
                }
            }
            else {
                text.format("Original failure: none%n");
            }
            ShipSnapshot ship = entity.component(ShipSnapshot.class).orElse(null);
            if (ship != null) {
                text.format("Operational: %s%n", ship.wreck() || structural.failed() ? "no (wreck)" : "yes");
            }
            return text.toString();
        }
    }
}
