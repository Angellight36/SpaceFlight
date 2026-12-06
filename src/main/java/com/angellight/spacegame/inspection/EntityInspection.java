package com.angellight.spacegame.inspection;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.LongSupplier;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.InspectionSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.navigation.NavigationCalculator;
import com.angellight.spacegame.navigation.NavigationReadout;
import com.angellight.spacegame.navigation.VelocityRepresentation;

/** Selects observations from immutable publications, independently of player input, live bodies and the camera. Use on the EDT. */
public final class EntityInspection implements Supplier<EntitySnapshot> {
    /** Automatic chooses the observed body's nearest other celestial surface; universe follows no body. */
    public enum ReferenceMode { AUTOMATIC, UNIVERSE, BODY }

    private final Supplier<List<EntitySnapshot>> source;
    private long defaultObserved;
    private final ForceDiagnosticsCache diagnostics;
    private List<EntitySnapshot> entities = List.of();
    private long observed;
    private long reference;
    private ReferenceMode mode = ReferenceMode.AUTOMATIC;
    private VelocityRepresentation velocityRepresentation = VelocityRepresentation.TARGET_UNIVERSE_AXES;
    private EntitySnapshot current;
    private boolean dirty = true;

    public EntityInspection(Supplier<List<EntitySnapshot>> source, EntityIdentity defaultObserved) {
        this(source, defaultObserved, new ForceDiagnosticsCache());
    }

    EntityInspection(Supplier<List<EntitySnapshot>> source, EntityIdentity defaultObserved, LongSupplier clock) {
        this(source, defaultObserved, new ForceDiagnosticsCache(clock));
    }

    private EntityInspection(Supplier<List<EntitySnapshot>> source, EntityIdentity defaultObserved, ForceDiagnosticsCache diagnostics) {
        this.source = Objects.requireNonNull(source, "source");
        this.diagnostics = diagnostics;
        this.defaultObserved = Objects.requireNonNull(defaultObserved, "defaultObserved").id();
        observed = this.defaultObserved;
        refresh();
    }

    /** Selects the new world's local ship and drops observations from the previous world. */
    public void resetSelection(EntityIdentity localShip) {
        defaultObserved = localShip.id();
        observed = defaultObserved;
        reference = 0;
        mode = ReferenceMode.AUTOMATIC;
        diagnostics.invalidate();
        dirty = true;
        refresh();
    }

    /** Updates only when a publication or selection changes; no live state is read and no physics is advanced. */
    public void refresh() {
        List<EntitySnapshot> publication = Objects.requireNonNull(source.get(), "publication");
        if (publication == entities && !dirty) {
            return;
        }
        if (!publication.isEmpty()) {
            for (EntitySnapshot entity : publication) {
                if (!entity.context().equals(publication.get(0).context())) {
                    throw new IllegalArgumentException("Inspection requires one consistent snapshot publication");
                }
            }
        }
        entities = List.copyOf(publication);
        EntitySnapshot selected = find(observed);
        if (selected == null) {
            selected = find(defaultObserved);
            if (selected == null && !entities.isEmpty()) {
                selected = entities.get(0);
            }
            if (selected != null) {
                observed = selected.identity().id();
            }
        }
        EntitySnapshot relative = mode == ReferenceMode.BODY ? find(reference) : null;
        if (mode == ReferenceMode.BODY && relative == null) {
            mode = ReferenceMode.AUTOMATIC;
        }
        BodyReference target = null;
        if (selected != null) {
            if (mode == ReferenceMode.BODY) {
                target = BodyReference.from(relative);
            }
            else if (mode == ReferenceMode.AUTOMATIC && selected.nearestOrbit().isPresent()) {
                target = selected.nearestOrbit().get().reference();
            }
        }
        current = selected == null ? null : SnapshotGenerator.inspect(selected, target);
        dirty = false;
    }

    @Override
    public EntitySnapshot get() {
        refresh();
        return current;
    }

    public List<EntitySnapshot> getEntities() {
        refresh();
        return entities;
    }

    /** Detailed force data has its own update stamp and may be older than the current HUD due to its independent refresh rate. */
    public Optional<ForceBreakdownSnapshot> getForceBreakdown() {
        refresh();
        return diagnostics.get(entities, current);
    }

    public void setDetailedForcesEnabled(boolean enabled) { diagnostics.setEnabled(enabled); }
    public boolean isDetailedForcesEnabled() { return diagnostics.isEnabled(); }
    public void setDiagnosticRefreshHz(double hz) { diagnostics.setRefreshHz(hz); }
    public double getDiagnosticRefreshHz() { return diagnostics.getRefreshHz(); }
    public long getDiagnosticCalculationCount() { return diagnostics.getCalculations(); }
    public long getLastDiagnosticNanos() { return diagnostics.getLastCalculationNanos(); }

    public long getObservedId() {
        refresh();
        return observed;
    }

    public ReferenceMode getReferenceMode() {
        refresh();
        return mode;
    }

    /** The explicit body choice, distinct from the automatically resolved reference in InspectionSnapshot. */
    public Optional<EntityIdentity> getReferenceBody() {
        refresh();
        EntitySnapshot body = mode == ReferenceMode.BODY ? find(reference) : null;
        return body == null ? Optional.empty() : Optional.of(body.identity());
    }

    public void observe(long identity) {
        requireBody(identity);
        observed = identity;
        dirty = true;
    }

    public void relativeTo(long identity) {
        requireBody(identity);
        reference = identity;
        mode = ReferenceMode.BODY;
        dirty = true;
    }

    public void relativeToUniverse() {
        mode = ReferenceMode.UNIVERSE;
        dirty = true;
    }

    public void relativeToNearest() {
        mode = ReferenceMode.AUTOMATIC;
        dirty = true;
    }

    /** Selects display axes only; this does not change a body's authoritative reference frame. */
    public void setVelocityRepresentation(VelocityRepresentation representation) {
        velocityRepresentation = Objects.requireNonNull(representation, "representation");
    }

    public VelocityRepresentation getVelocityRepresentation() { return velocityRepresentation; }

    /** Calculates navigation instrumentation from the current immutable publication. */
    public Optional<NavigationReadout> getNavigationReadout() {
        refresh();
        if (current == null) {
            return Optional.empty();
        }
        InspectionSnapshot inspected = current.component(InspectionSnapshot.class).orElse(null);
        Optional<BodyReference> target = inspected == null ? Optional.empty() : inspected.reference();
        if (target.isPresent() && target.orElseThrow().identity().id() == current.identity().id()) {
            target = Optional.empty();
        }
        return Optional.of(NavigationCalculator.calculate(current.identity().id(), current.physics(), current.component(ShipSnapshot.class), target, velocityRepresentation));
    }

    private void requireBody(long identity) {
        refresh();
        if (find(identity) == null) {
            throw new IllegalArgumentException("Body is not in the current publication: " + identity);
        }
    }

    private EntitySnapshot find(long identity) {
        for (EntitySnapshot entity : entities) if (entity.identity().id() == identity) {
            return entity;
        }
        return null;
    }

}
