package com.angellight.spacegame.client.render;

import java.awt.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.angellight.engine.geometry.Position;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.VisualSnapshot;

/** Adapts complete remote observations to renderer objects on the desktop update thread. */
public final class SnapshotPresentation {
    private static final double DEFAULT_MARKER_RADIUS = 0.5;
    private final RenderableRegistry registry;
    private final Map<Long, Visual> visuals = new HashMap<>();

    /**
     * Creates a presentation that will register snapshot-owned visuals in the supplied registry.
     *
     * @param registry client render registry receiving the presented visuals
     */
    public SnapshotPresentation(RenderableRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Reconciles a publication while keeping each existing compatible visual and its position view.
     *
     * @param snapshots complete immutable publication to present, keyed internally by persistent entity identity
     */
    public void apply(List<EntitySnapshot> snapshots) {
        Set<Long> present = new HashSet<>();
        for (EntitySnapshot entity : snapshots) {
            long id = entity.identity().id();
            present.add(id);
            boolean ship = entity.component(ShipSnapshot.class).isPresent();
            boolean celestial = entity.component(CelestialSnapshot.class).isPresent();
            VisualSnapshot shape = entity.component(VisualSnapshot.class).orElse(null);
            Visual visual = visuals.get(id);
            if (visual == null || !compatible(visual, shape, ship, celestial)) {
                if (visual != null) {
                    registry.remove(visual.renderable());
                }
                visual = create(entity, shape, ship, celestial);
                visuals.put(id, visual);
                registry.add(visual.renderable());
            } else {
                update(entity, visual, shape, celestial);
            }
        }
        var iterator = visuals.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!present.contains(entry.getKey())) {
                registry.remove(entry.getValue().renderable());
                iterator.remove();
            }
        }
    }

    /**
     * Returns the current visual for a persistent entity ID, or null when absent.
     *
     * @param entityId persistent entity identity from the latest publication
     * @return the current visual for a persistent entity ID, or null when absent
     */
    public Renderable find(long entityId) {
        Visual visual = visuals.get(entityId);
        return visual == null ? null : visual.renderable();
    }

    /** Removes only visuals registered by this presentation. */
    public void clear() {
        for (Visual visual : visuals.values()) registry.remove(visual.renderable());
        visuals.clear();
    }

    /** Keeps a stable instance only while its rendering representation still matches snapshot data. */
    private static boolean compatible(Visual visual, VisualSnapshot shape, boolean ship, boolean celestial) {
        if (celestial) {
            return visual.renderable() instanceof BodyRenderable;
        }
        if (shape != null) {
            return visual.renderable() instanceof GeometryRenderable;
        }
        return ship ? visual.renderable() instanceof ShipRenderable : visual.renderable() instanceof BodyRenderable;
    }

    /** Creates one local renderable from immutable appearance data and snapshot world coordinates. */
    private static Visual create(EntitySnapshot entity, VisualSnapshot shape, boolean ship, boolean celestial) {
        var position = entity.physics().position();
        Position anchor = new Position(position.x(), position.y());
        if (celestial) {
            BodyRenderable body = new BodyRenderable(anchor, radius(entity), color(entity), entity.identity().id());
            body.setOrientation(entity.physics().heading());
            return new Visual(body, anchor, null);
        }
        if (shape != null) {
            Angle2D heading = new Angle2D(entity.physics().heading());
            return new Visual(new GeometryRenderable(anchor, heading, shape), anchor, heading);
        }
        if (ship) {
            Angle2D heading = new Angle2D(entity.physics().heading());
            return new Visual(new ShipRenderable(anchor, heading), anchor, heading);
        }
        BodyRenderable body = new BodyRenderable(anchor, radius(entity), color(entity), entity.identity().id());
        body.setOrientation(entity.physics().heading());
        return new Visual(body, anchor, null);
    }

    /** Updates the retained renderable in place so registries and camera targets keep stable identity. */
    private static void update(EntitySnapshot entity, Visual visual, VisualSnapshot shape, boolean celestial) {
        var position = entity.physics().position();
        visual.position().setPos(position.x(), position.y());
        if (celestial && visual.renderable() instanceof BodyRenderable body) {
            body.setRadius(radius(entity));
            body.setColor(color(entity));
            body.setOrientation(entity.physics().heading());
        } else if (visual.renderable() instanceof GeometryRenderable geometry) {
            visual.heading().setAngle(entity.physics().heading());
            geometry.update(shape);
        } else if (visual.renderable() instanceof BodyRenderable body) {
            body.setRadius(radius(entity));
            body.setColor(color(entity));
            body.setOrientation(entity.physics().heading());
        } else {
            visual.heading().setAngle(entity.physics().heading());
        }
    }

    /** Selects a celestial display radius or a bounded marker size for other entities. */
    private static double radius(EntitySnapshot entity) {
        var celestial = entity.component(CelestialSnapshot.class);
        if (celestial.isPresent()) {
            return celestial.orElseThrow().radius();
        }
        double collisionRadius = entity.physics().collisionRadius().orElse(DEFAULT_MARKER_RADIUS);
        return collisionRadius > 0 ? collisionRadius : DEFAULT_MARKER_RADIUS;
    }

    /** Uses snapshot classification colors without reconstructing client-side simulation entities. */
    private static Color color(EntitySnapshot entity) {
        var celestial = entity.component(CelestialSnapshot.class);
        return celestial.isPresent() ? BodyRenderable.defaultColor(celestial.orElseThrow().kind()) : Color.LIGHT_GRAY;
    }

    private record Visual(Renderable renderable, Position position, Angle2D heading) { }
}
