package com.angellight.spacegame.client.inspection;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Formatter;
import java.util.Locale;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;

/** Formats authoritative contact observations for the selected body's copyable inspection readout. */
final class ContactDiagnosticsText {
    private ContactDiagnosticsText() { }

    /** Formats the selected entity's rigid contacts and solved support forces when present. */
    static String format(EntitySnapshot entity) {
        CollisionSnapshot collider = entity.component(CollisionSnapshot.class).orElse(null);
        if (collider == null) {
            return "\n\nCollision diagnostics unavailable for this body.";
        }
        try (var text = new Formatter(Locale.ROOT)) {
            text.format("%n%nCollision at update %d (C toggles overlay)%n", entity.context().update());
            text.format("Bounding radius %.6g m | kinetic energy %s J%n", collider.boundingRadius(), energy(collider.kineticEnergy()));
            if (collider.contacts().isEmpty()) {
                text.format("No contacts in this update.%n");
            }
            for (CollisionSnapshot.Contact contact : collider.contacts()) {
                text.format("%nActive contact with physical #%d%n", contact.otherBodyId());
                text.format("Point offset (%.5g, %.5g) m | normal (%.4g, %.4g)%n", contact.pointOffset().x(), contact.pointOffset().y(), contact.normal().x(), contact.normal().y());
                text.format("Solved support force (%.5g, %.5g) N%n", contact.force().x(), contact.force().y());
            }
            return text.toString();
        }
    }

    private static String energy(OptionalDouble value) {
        return value.isPresent() ? String.format(Locale.ROOT, "%.6g", value.getAsDouble()) : "unavailable";
    }
}
