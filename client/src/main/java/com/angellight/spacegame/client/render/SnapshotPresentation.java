package com.angellight.spacegame.client.render;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.VisualSnapshot;

/** Reconciles immutable publications with retained presentation objects. */
public final class SnapshotPresentation {
    private final RenderableRegistry registry;
    private final Map<Long, SceneObject> objects = new HashMap<>();

    public SnapshotPresentation(RenderableRegistry registry) { this.registry = registry; }

    public void apply(List<EntitySnapshot> snapshots) {
        registry.frames().apply(snapshots);
        HashSet<Long> present = new HashSet<>();
        for (EntitySnapshot entity : snapshots) {
            if (entity.component(VisualSnapshot.class).isEmpty()) continue;
            long id = entity.identity().id();
            present.add(id);
            SceneObject object = objects.get(id);
            if (object == null) {
                object = new SceneObject(entity);
                objects.put(id, object);
                registry.add(object);
            } else object.update(entity);
        }
        var iterator = objects.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!present.contains(entry.getKey())) {
                registry.remove(entry.getValue());
                iterator.remove();
            }
        }
    }
    public SceneObject find(long id) { return objects.get(id); }
    public void clear() {
        for (SceneObject object : objects.values()) registry.remove(object);
        objects.clear();
        registry.frames().clear();
    }
}
