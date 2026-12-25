package com.angellight.spacegame.client.render;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.FrameHierarchy;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.physics.SpatialTransform;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.FrameSnapshot;

/** Read-only presentation frames. Rebuilds links only when publication topology changes. */
public final class SceneFrames {
    public static final long ROOT = -1;
    private final Map<Long, Entry> entries = new HashMap<>();
    private IdentityRegistry identities;
    private Entry root;
    private long universe = Long.MAX_VALUE;

    public SceneFrames() { clear(); }

    public void setUniverse(long id) {
        universe = id;
        clear();
    }

    void clear() {
        entries.clear();
        identities = new IdentityRegistry();
        root = new Entry(universe, ROOT);
        identities.register(root);
    }

    void apply(List<EntitySnapshot> snapshots) {
        boolean changed = entries.size() != snapshots.size();
        if (!changed) {
            for (EntitySnapshot entity : snapshots) {
                Entry entry = entries.get(entity.identity().id());
                if (entry == null || entry.parent != parent(entity)) {
                    changed = true;
                    break;
                }
            }
        }
        if (changed)
            rebuild(snapshots);
        for (EntitySnapshot entity : snapshots) {
            Entry entry = entries.get(entity.identity().id());
            FrameSnapshot frame = entity.component(FrameSnapshot.class).orElse(null);
            var position = frame == null ? entity.physics().position() : frame.position();
            var rotation = frame == null ? entity.physics().orientation() : frame.rotation();
            entry.position.set(position.x(), position.y(), position.z());
            entry.orientation.set(rotation.x(), rotation.y(), rotation.z(), rotation.w());
        }
    }

    private void rebuild(List<EntitySnapshot> snapshots) {
        clear();
        Map<Long, List<Entry>> children = new HashMap<>();
        for (EntitySnapshot entity : snapshots) {
            Entry entry = new Entry(entity.identity().id(), parent(entity));
            entries.put(entity.identity().id(), entry);
            identities.register(entry);
            List<Entry> siblings = children.get(entry.parent);
            if (siblings == null) {
                siblings = new ArrayList<>();
                children.put(entry.parent, siblings);
            }
            siblings.add(entry);
        }
        ArrayDeque<Entry> pending = new ArrayDeque<>();
        for (var group : children.entrySet()) {
            if (!entries.containsKey(group.getKey())) {
                for (Entry entry : group.getValue()) {
                    FrameHierarchy.attachNew(entry, root.id, identities);
                    pending.addLast(entry);
                }
            }
        }
        int visited = 0;
        while (!pending.isEmpty()) {
            Entry parent = pending.removeFirst();
            visited++;
            List<Entry> descendants = children.get(parent.id.getValue());
            if (descendants == null)
                continue;
            for (Entry entry : descendants) {
                FrameHierarchy.attachNew(entry, parent.id, identities);
                pending.addLast(entry);
            }
        }
        if (visited != snapshots.size())
            throw new IllegalArgumentException("Cyclic presentation frames");
    }

    private static long parent(EntitySnapshot entity) {
        FrameSnapshot pose = entity.component(FrameSnapshot.class).orElse(null);
        return pose == null ? ROOT : pose.parent();
    }

    public boolean contains(long id) { return id == ROOT || id == universe || entries.containsKey(id); }

    /** Resolves a pose through the shared ancestor without flattening to universe positions. */
    public boolean resolve(long source, long target, SpatialTransform output) {
        Entry a = entry(source);
        Entry b = entry(target);
        if (a == null || b == null)
            return false;
        ReferenceFrameTransform.resolveSpatial(a, b, identities, output);
        return true;
    }

    public long parent(long id) {
        Entry entry = entries.get(id);
        return entry == null ? ROOT : entry.parent;
    }

    private Entry entry(long id) { return id == ROOT || id == universe ? root : entries.get(id); }

    private static final class Entry implements ImmutableReferenceFrame {
        private final ID id;
        private final long parent;
        private final FrameHierarchy hierarchy = new FrameHierarchy();
        private final Vec3 position = new Vec3(0, 0, 0);
        private final Quaternion orientation = new Quaternion();

        private Entry(long id, long parent) { this.id = new ID(id); this.parent = parent; }
        @Override public ID getID() { return id; }
        @Override public FrameHierarchy getFrameHierarchy() { return hierarchy; }
        @Override public Vec3 getPosition() { return new Vec3(position); }
        @Override public void getPosition(Vec3 output) { output.set(position); }
        @Override public Quaternion getOrientation() { return new Quaternion(orientation); }
        @Override public void getOrientation(Quaternion output) { output.set(orientation); }
    }
}
