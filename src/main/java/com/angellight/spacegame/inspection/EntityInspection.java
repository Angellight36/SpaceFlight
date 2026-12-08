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

    /** Creates an inspection view backed by publications, initially selecting the supplied entity ID. */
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

    /** Returns the current selected observation, or null if the publication has no entities. */
    @Override
    public EntitySnapshot get() {
        refresh();
        return current;
    }

    /** Returns the immutable entity list from the most recently refreshed publication. */
    public List<EntitySnapshot> getEntities() {
        refresh();
        return entities;
    }

    /** Detailed force data has its own update stamp and may be older than the current HUD due to its independent refresh rate. */
    public Optional<ForceBreakdownSnapshot> getForceBreakdown() {
        refresh();
        return diagnostics.get(entities, current);
    }

    /** Enables or disables on-demand detailed force reconstruction. */
    public void setDetailedForcesEnabled(boolean enabled) { diagnostics.setEnabled(enabled); }
    /** Returns whether detailed force reconstruction is enabled. */
    public boolean isDetailedForcesEnabled() { return diagnostics.isEnabled(); }
    /** Sets the maximum force-diagnostic refresh frequency in hertz. */
    public void setDiagnosticRefreshHz(double hz) { diagnostics.setRefreshHz(hz); }
    /** Returns the configured force-diagnostic refresh frequency in hertz. */
    public double getDiagnosticRefreshHz() { return diagnostics.getRefreshHz(); }
    /** Returns the number of detailed force calculations completed by the cache. */
    public long getDiagnosticCalculationCount() { return diagnostics.getCalculations(); }
    /** Returns the duration of the last detailed force calculation in nanoseconds. */
    public long getLastDiagnosticNanos() { return diagnostics.getLastCalculationNanos(); }

    /** Returns the persistent identity selected for observation. */
    public long getObservedId() {
        refresh();
        return observed;
    }

    /** Returns how the reference body is selected for inspection. */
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

    /** Selects an entity from the current publication; rejects identities that are absent. */
    public void observe(long identity) {
        requireBody(identity);
        observed = identity;
        dirty = true;
    }

    /** Selects a specific current entity as the reference for subsequent observations. */
    public void relativeTo(long identity) {
        requireBody(identity);
        reference = identity;
        mode = ReferenceMode.BODY;
        dirty = true;
    }

    /** Selects the stationary universe as the inspection reference. */
    public void relativeToUniverse() {
        mode = ReferenceMode.UNIVERSE;
        dirty = true;
    }

    /** Selects the nearest celestial body automatically when the observation is refreshed. */
    public void relativeToNearest() {
        mode = ReferenceMode.AUTOMATIC;
        dirty = true;
    }

    /** Selects display axes only; this does not change a body's authoritative reference frame. */
    public void setVelocityRepresentation(VelocityRepresentation representation) {
        velocityRepresentation = Objects.requireNonNull(representation, "representation");
    }

    /** Returns the coordinate axes chosen for velocity display. */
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

    /** Refreshes the publication and rejects an identity it does not contain. */
    private void requireBody(long identity) {
        refresh();
        if (find(identity) == null) {
            throw new IllegalArgumentException("Body is not in the current publication: " + identity);
        }
    }

    /** Looks up a persistent entity identity in the current publication. */
    private EntitySnapshot find(long identity) {
        for (EntitySnapshot entity : entities) if (entity.identity().id() == identity) {
            return entity;
        }
        return null;
    }

}
