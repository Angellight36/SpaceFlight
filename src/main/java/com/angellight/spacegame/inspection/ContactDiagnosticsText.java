package com.angellight.spacegame.inspection;

import java.util.Formatter;
import java.util.Locale;
import java.util.OptionalDouble;

import com.angellight.spacegame.snapshot.ColliderGeometrySnapshot;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;

/** Formats authoritative contact observations for the selected body's copyable inspection readout. */
final class ContactDiagnosticsText {
    private ContactDiagnosticsText() { }

    /** Formats the selected entity's collision snapshot, including failure and contact data when present. */
    static String format(EntitySnapshot entity) {
        CollisionSnapshot collider = entity.component(CollisionSnapshot.class).orElse(null);
        if (collider == null) {
            return "\n\nCollision diagnostics unavailable for this body.";
        }
        try (var text = new Formatter(Locale.ROOT)) {
            text.format("%n%nCollision at update %d (C toggles overlay)%n", entity.context().update());
            String radius = entity.component(ColliderGeometrySnapshot.class).isPresent() ? "Bounding radius" : "True radius";
            text.format("%s %.6g m | max cut per contact %.6g m%s%n", radius, collider.trueRadius(), collider.maximumCompression(), collider.failed() ? " | FAILED" : "");
            text.format("Kinetic %s J | stored elastic %s J%n", energy(collider.kineticEnergy()), energy(collider.elasticEnergy()));
            if (collider.failure().isPresent()) {
                var failure = collider.failure().orElseThrow();
                text.format("Failure with physical #%d | demand %.6g m | capacity %.6g m%n", failure.otherBodyId(), failure.requiredCompression(), failure.availableCompression());
            }
            if (collider.lastRigidTransfer().isPresent()) {
                var transfer = collider.lastRigidTransfer().orElseThrow();
                text.format("Last rigid impulse with physical #%d (%.5g, %.5g) N s%n", transfer.otherBodyId(), transfer.impulse().x(), transfer.impulse().y());
                text.format("Last rigid losses in J | normal %s | friction %s%n", energy(transfer.normalLoss()), energy(transfer.frictionLoss()));
            }
            if (collider.contacts().isEmpty()) {
                text.format("No contacts in this update.%n");
            }
            for (CollisionSnapshot.Contact contact : collider.contacts()) {
                text.format("%nPhysical #%d (%s)%n", contact.otherBodyId(), contact.active() ? "active" : "ended this update");
                text.format("Point offset (%.5g, %.5g) m | normal (%.4g, %.4g)%n", contact.pointOffset().x(), contact.pointOffset().y(), contact.normal().x(), contact.normal().y());
                text.format("Cut %.6g m | other cut %.6g m%n", contact.compression(), contact.otherCompression());
                text.format("Force (%.5g, %.5g) N | rigid impulse (%.5g, %.5g) N s%n", contact.force().x(), contact.force().y(), contact.rigidImpulse().x(), contact.rigidImpulse().y());
                text.format("Pair losses in J | material %s | friction %s | rigid normal %s%n", energy(contact.dampingLoss()), energy(contact.frictionLoss()), energy(contact.rigidNormalLoss()));
            }
            return text.toString();
        }
    }

    private static String energy(OptionalDouble value) {
        return value.isPresent() ? String.format(Locale.ROOT, "%.6g", value.getAsDouble()) : "unavailable";
    }
}
