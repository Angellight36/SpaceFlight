package com.angellight.spacegame.client.construction;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.EnumSet;
import java.util.Locale;
import java.util.function.Predicate;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.SceneFrames;
import com.angellight.spacegame.client.render.SceneObject;
import com.angellight.spacegame.client.render.ScenePicker;
import com.angellight.spacegame.client.render.SnapshotPresentation;
import com.angellight.spacegame.client.ui.UIComponent;
import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.construction.ThrottleBinding;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.network.ConstructionRequest;
import com.angellight.spacegame.network.ConstructionResult;
import com.angellight.spacegame.network.ConstructionSession;
import com.angellight.spacegame.physics.SpatialTransform;
import com.angellight.spacegame.snapshot.ConstructionSnapshot;
import com.angellight.spacegame.snapshot.FrameSnapshot;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Desktop construction mode and local placement preview. Sends intent through the normal client transport. */
public final class WorkshopControls implements UIComponent {
    private static final ComponentPreset[] PRESETS = ComponentPreset.values();
    private static final ThrottleBinding.Channel[] CHANNELS = ThrottleBinding.Channel.values();
    private static final KeyboardKey[] PRESET_KEYS = {KeyboardKey.DIGIT_1, KeyboardKey.DIGIT_2, KeyboardKey.DIGIT_3, KeyboardKey.DIGIT_4, KeyboardKey.DIGIT_5, KeyboardKey.DIGIT_6};
    private static final KeyboardKey[] POSITIVE = {KeyboardKey.D, KeyboardKey.W, KeyboardKey.E, KeyboardKey.I, KeyboardKey.J, KeyboardKey.U};
    private static final KeyboardKey[] NEGATIVE = {KeyboardKey.A, KeyboardKey.S, KeyboardKey.Q, KeyboardKey.K, KeyboardKey.L, KeyboardKey.O};
    private static final KeyboardKey[] COMMANDS = {KeyboardKey.F2, KeyboardKey.N, KeyboardKey.F, KeyboardKey.G, KeyboardKey.DIGIT_0, KeyboardKey.M, KeyboardKey.T, KeyboardKey.P, KeyboardKey.H, KeyboardKey.R, KeyboardKey.Y, KeyboardKey.DELETE, KeyboardKey.C, KeyboardKey.V, KeyboardKey.B, KeyboardKey.MINUS, KeyboardKey.EQUALS, KeyboardKey.X, KeyboardKey.OPEN_BRACKET, KeyboardKey.CLOSE_BRACKET, KeyboardKey.ENTER, KeyboardKey.ESCAPE};
    private static final double[] INCREMENTS = {0.01, 0.1, 1, 10, 100, 1000};
    private final Camera camera;
    private final RenderableRegistry renderables;
    private final SnapshotPresentation presentation;
    private final EntityInspection inspection;
    private final ScenePicker picker;
    private final Predicate<ConstructionRequest> sender;
    private final EnumSet<KeyboardKey> held = EnumSet.noneOf(KeyboardKey.class);
    private final SpatialTransform relative = new SpatialTransform();
    private final Vec3 position = new Vec3(0, 0, 0);
    private final Vec3 angles = new Vec3(0, 0, 0);
    private final Quaternion rotation = new Quaternion();
    private final double[] axisRepeat = new double[6];
    private final int[] queued = new int[CHANNELS.length];
    private ConstructionSession session;
    private ComponentPreset preset = ComponentPreset.BEAM;
    private Geometry ghost;
    private long frame = SceneFrames.ROOT;
    private long moving = -1, marked = -1, selecting = -1;
    private long sequence, pending, manual = -1;
    private double pendingSeconds;
    private int manualValue, increment = 1;
    private boolean build, orbit, snap = true, rejected, initialPublication, flightArmed;
    private Vec3 markedSurface;
    private String feedback = "";

    public WorkshopControls(Camera camera, RenderableRegistry renderables, SnapshotPresentation presentation, EntityInspection inspection, ScenePicker picker, Predicate<ConstructionRequest> sender) {
        this.camera = camera;
        this.renderables = renderables;
        this.presentation = presentation;
        this.inspection = inspection;
        this.picker = picker;
        this.sender = sender;
    }

    public boolean isBuilding() { return build; }

    public void begin(ConstructionSession welcome) {
        clear();
        session = welcome;
        frame = welcome.universe();
        initialPublication = true;
    }

    public void clear() {
        session = null;
        build = false;
        sequence = pending = 0;
        selecting = marked = manual = -1;
        markedSurface = null;
        feedback = "";
        cancelGhost();
        picker.clear();
        java.util.Arrays.fill(queued, 0);
        manualValue = 0;
        flightArmed = false;
    }

    /** Selects new or loaded components only after they appear in the authoritative publication. */
    public void published() {
        if (session == null)
            return;
        if (initialPublication) {
            initialPublication = false;
            for (var entity : inspection.getEntities()) {
                var construction = entity.component(ConstructionSnapshot.class).orElse(null);
                if (construction != null && construction.owner() == session.owner() && presentation.find(entity.identity().id()) != null) {
                    selecting = entity.identity().id();
                    break;
                }
            }
        }
        SceneObject found = presentation.find(selecting);
        if (found != null) {
            inspection.observe(selecting);
            camera.follow(found);
            camera.setWorldScale(new WorldScale(72));
            frame = selecting;
            orbit = false;
            selecting = -1;
        }
    }

    public void accepted(ConstructionResult result) {
        if (session == null || result.generation() != session.generation())
            return;
        feedback = result.message();
        if (result.sequence() != pending)
            return;
        pending = 0;
        rejected = !result.accepted();
        if (result.accepted() && (result.entity() >= 0 || moving >= 0)) {
            selecting = result.entity() >= 0 ? result.entity() : moving;
            cancelGhost();
            published();
        }
    }

    /** Updates local pose, mode shortcuts and signed thrust. Flight channels are released in build mode. */
    public void step(double seconds, KeyboardState keys, boolean ready) {
        if (session != null && ready) {
            if (pending != 0 && (pendingSeconds -= seconds) <= 0) {
                pending = 0;
                feedback = "No reply. Check the latest world before retrying.";
            }
            boolean control = keys.isDown(KeyboardKey.CONTROL);
            if (pressed(keys, KeyboardKey.F2)) {
                build = !build;
                if (build && frame == session.universe() && session.orbitFrame() >= 0) {
                    chooseFrame(session.orbitFrame(), true);
                    beginGhost(preset.geometry(), -1);
                }
                if (!build)
                    cancelGhost();
            }
            if (build && !control && pending == 0)
                buildInputs(seconds, keys);
            if (!flightArmed && controlsNeutral(keys))
                flightArmed = true;
            flight(keys, flightArmed && !build && !control && !keys.isDown(KeyboardKey.SHIFT));
            updatePreview();
        }
        for (KeyboardKey key : COMMANDS)
            track(keys, key);
        for (KeyboardKey key : PRESET_KEYS)
            track(keys, key);
    }

    private void buildInputs(double seconds, KeyboardState keys) {
        if (pressed(keys, KeyboardKey.ESCAPE)) {
            if (ghost != null)
                cancelGhost();
            else
                build = false;
            return;
        }
        for (int i = 0; i < PRESET_KEYS.length; i++) {
            if (pressed(keys, PRESET_KEYS[i])) {
                preset = PRESETS[i];
                beginGhost(preset.geometry(), -1);
            }
        }
        long selected = inspection.getObservedId();
        SceneObject object = presentation.find(selected);
        if (pressed(keys, KeyboardKey.N))
            beginGhost(preset.geometry(), -1);
        if (pressed(keys, KeyboardKey.G) && session.orbitFrame() >= 0)
            chooseFrame(session.orbitFrame(), true);
        if (pressed(keys, KeyboardKey.DIGIT_0))
            chooseFrame(session.universe(), false);
        if (pressed(keys, KeyboardKey.F) && object != null)
            chooseFrame(selected, false);
        if (pressed(keys, KeyboardKey.X))
            snap = !snap;
        if (pressed(keys, KeyboardKey.OPEN_BRACKET))
            increment = Math.max(0, increment - 1);
        if (pressed(keys, KeyboardKey.CLOSE_BRACKET))
            increment = Math.min(INCREMENTS.length - 1, increment + 1);
        if (pressed(keys, KeyboardKey.M) && editable(object))
            beginMove(object);
        if (ghost != null) {
            adjustPose(seconds, keys);
            if (pressed(keys, KeyboardKey.ENTER))
                confirm();
            return;
        }
        if (pressed(keys, KeyboardKey.T) && editable(object)) {
            marked = selected;
            markedSurface = picker.pickedSurface(selected);
            feedback = "First endpoint #" + selected + ". Select the other component.";
        }
        if (pressed(keys, KeyboardKey.P))
            attach(object, ConstructionRequest.Joint.POINT, keys.isDown(KeyboardKey.SHIFT));
        if (pressed(keys, KeyboardKey.H))
            attach(object, ConstructionRequest.Joint.HINGE, keys.isDown(KeyboardKey.SHIFT));
        if (pressed(keys, KeyboardKey.R))
            attach(object, ConstructionRequest.Joint.RIGID, keys.isDown(KeyboardKey.SHIFT));
        if (pressed(keys, KeyboardKey.Y) && editable(object) && marked >= 0)
            detach(object, keys.isDown(KeyboardKey.SHIFT));
        if (pressed(keys, KeyboardKey.DELETE) && editable(object))
            request(new ConstructionRequest.Remove(selected));
        configure(keys, object);
    }

    private void chooseFrame(long id, boolean orbital) {
        if (!renderables.frames().contains(id))
            return;
        frame = id;
        orbit = orbital;
        position.set(0, 0, 0);
        angles.set(0, 0, 0);
        rejected = false;
        Vec3 focus = orbital ? session.orbitPosition().vector() : new Vec3(0, 0, 0);
        camera.focusAt(frame, focus);
        camera.setWorldScale(new WorldScale(72));
    }

    private void beginGhost(Geometry geometry, long editing) {
        if (!renderables.frames().contains(frame))
            chooseFrame(session.universe(), false);
        ghost = geometry;
        moving = editing;
        position.set(0, 0, 0);
        angles.set(0, 0, 0);
        rotation.set(0, 0, 0, 1);
        rejected = false;
    }

    private void beginMove(SceneObject object) {
        var pose = object.snapshot().component(FrameSnapshot.class).orElse(null);
        if (pose == null)
            return;
        chooseFrame(pose.parent(), false);
        beginGhost(object.snapshot().component(com.angellight.spacegame.snapshot.VisualSnapshot.class).orElseThrow().geometry(), object.id());
        position.set(pose.position().vector());
        camera.focusAt(frame, position);
        rotation.set(pose.rotation().quaternion());
    }

    private void adjustPose(double seconds, KeyboardState keys) {
        boolean changed = false;
        for (int i = 0; i < POSITIVE.length; i++) {
            int direction = axis(keys, i);
            double amount = motion(seconds, direction, i);
            if (amount == 0)
                continue;
            Vec3 target = i < 3 ? position : angles;
            double step = i < 3 ? INCREMENTS[increment] : Math.PI / 12;
            double change = amount * step;
            switch (i % 3) {
                case 0 -> target.x += change;
                case 1 -> target.y += change;
                case 2 -> target.z += change;
                default -> throw new AssertionError();
            }
            changed = true;
        }
        if (angles.length() > 0) {
            Quaternion delta = new Quaternion();
            Quaternion.fromRotationVector(angles, delta);
            Quaternion.multiply(delta, rotation, rotation);
            angles.set(0, 0, 0);
        }
        if (changed)
            rejected = false;
    }

    private double motion(double seconds, int direction, int axis) {
        if (direction == 0) {
            axisRepeat[axis] = 0;
            return 0;
        }
        if (!snap)
            return direction * seconds * 6;
        axisRepeat[axis] -= seconds;
        if (axisRepeat[axis] > 0)
            return 0;
        axisRepeat[axis] = 0.12;
        return direction;
    }

    private void confirm() {
        var localPosition = SnapshotVector.copyOf(position);
        var localRotation = SnapshotRotation.copyOf(rotation);
        if (moving < 0)
            request(new ConstructionRequest.Place(preset, frame, orbit, localPosition, localRotation));
        else {
            if (orbit)
                localPosition = SnapshotVector.copyOf(VectorMath.add(position, session.orbitPosition().vector()));
            request(new ConstructionRequest.Move(moving, frame, localPosition, localRotation));
        }
    }

    private void attach(SceneObject second, ConstructionRequest.Joint joint, boolean surface) {
        SceneObject first = presentation.find(marked);
        if (!editable(first) || !editable(second) || first == second) {
            feedback = "Mark the first component with T and select a different component.";
            return;
        }
        if (!renderables.frames().resolve(second.id(), first.id(), relative))
            return;
        Vec3 center = new Vec3(0, 0, 0);
        relative.getTranslation(center);
        Geometry shape = geometry(first);
        Geometry counterpart = geometry(second);
        Vec3 point = surface && markedSurface != null ? markedSurface : automaticAnchor(shape, counterpart, center, relative);
        if (point == null) {
            feedback = "Pick an anchor on the first component before marking it.";
            return;
        }
        Vec3 normal = surfaceNormal(shape, point);
        request(new ConstructionRequest.Attach(first.id(), second.id(), SnapshotVector.copyOf(point), SnapshotVector.copyOf(normal), joint));
    }

    private static Geometry geometry(SceneObject object) {
        return object.snapshot().component(com.angellight.spacegame.snapshot.VisualSnapshot.class).orElseThrow().geometry();
    }

    private static Vec3 automaticAnchor(Geometry geometry, Geometry other, Vec3 toward, SpatialTransform toFirst) {
        if (toward.length() == 0)
            return null;
        if (geometry instanceof Box box) {
            Vec3 axis = new Vec3(0, 0, 0);
            Vec3 point = new Vec3(clamp(toward.x, box.halfX()), clamp(toward.y, box.halfY()), clamp(toward.z, box.halfZ()));
            toFirst.inverseTransformDirection(new Vec3(-Math.copySign(1, toward.x), 0, 0), axis);
            double x = Math.abs(toward.x) / (box.halfX() + other.support(axis));
            toFirst.inverseTransformDirection(new Vec3(0, -Math.copySign(1, toward.y), 0), axis);
            double y = Math.abs(toward.y) / (box.halfY() + other.support(axis));
            toFirst.inverseTransformDirection(new Vec3(0, 0, -Math.copySign(1, toward.z)), axis);
            double z = Math.abs(toward.z) / (box.halfZ() + other.support(axis));
            if (x >= y && x >= z)
                point.x = Math.copySign(box.halfX(), toward.x);
            else if (y >= z)
                point.y = Math.copySign(box.halfY(), toward.y);
            else
                point.z = Math.copySign(box.halfZ(), toward.z);
            return point;
        }
        if (geometry instanceof com.angellight.spacegame.geometry.Sphere sphere)
            return VectorMath.scale(VectorMath.normalize(toward), sphere.radius());
        return null;
    }

    private static double clamp(double value, double extent) { return Math.max(-extent, Math.min(extent, value)); }

    private static Vec3 surfaceNormal(Geometry geometry, Vec3 point) {
        if (geometry instanceof Box box) {
            double x = Math.abs(point.x) / box.halfX(), y = Math.abs(point.y) / box.halfY(), z = Math.abs(point.z) / box.halfZ();
            if (x >= y && x >= z)
                return new Vec3(Math.copySign(1, point.x), 0, 0);
            if (y >= z)
                return new Vec3(0, Math.copySign(1, point.y), 0);
            return new Vec3(0, 0, Math.copySign(1, point.z));
        }
        return VectorMath.normalize(point);
    }

    private void detach(SceneObject object, boolean one) {
        long id = -1;
        if (one) {
            var component = object.snapshot().component(ConstructionSnapshot.class).orElseThrow();
            for (var link : component.links())
                if (link.other() == marked)
                    id = Math.max(id, link.id());
            if (id < 0) {
                feedback = "No point connections to the marked component.";
                return;
            }
        }
        request(new ConstructionRequest.Detach(marked, object.id(), id));
    }

    private void configure(KeyboardState keys, SceneObject object) {
        if (!editable(object))
            return;
        var thrust = object.snapshot().component(ConstructionSnapshot.class).orElseThrow().thruster();
        if (thrust == null)
            return;
        ThrottleBinding binding = thrust.binding();
        SnapshotVector direction = thrust.direction();
        double maximum = thrust.maximumForce();
        if (pressed(keys, KeyboardKey.C)) {
            int index = binding == null ? 0 : binding.channel().ordinal() + 1;
            binding = index == CHANNELS.length ? null : new ThrottleBinding(CHANNELS[index], binding == null ? 1 : binding.polarity());
        } else if (pressed(keys, KeyboardKey.V) && binding != null) {
            binding = new ThrottleBinding(binding.channel(), -binding.polarity());
        } else if (pressed(keys, KeyboardKey.B)) {
            direction = nextDirection(direction);
        } else if (pressed(keys, KeyboardKey.MINUS)) {
            maximum = Math.max(0, maximum - 100);
        } else if (pressed(keys, KeyboardKey.EQUALS)) {
            maximum = Math.min(10_000_000, maximum + 100);
        } else
            return;
        request(new ConstructionRequest.Configure(object.id(), binding, direction, maximum));
    }

    private static SnapshotVector nextDirection(SnapshotVector old) {
        SnapshotVector[] directions = {new SnapshotVector(1, 0, 0), new SnapshotVector(0, 1, 0), new SnapshotVector(0, 0, 1), new SnapshotVector(-1, 0, 0), new SnapshotVector(0, -1, 0), new SnapshotVector(0, 0, -1)};
        for (int i = 0; i < directions.length; i++)
            if (old.dot(directions[i]) > 0.999)
                return directions[(i + 1) % directions.length];
        return directions[0];
    }

    private static boolean controlsNeutral(KeyboardState keys) {
        if (keys.isDown(KeyboardKey.F6) || keys.isDown(KeyboardKey.F7))
            return false;
        for (int index = 0; index < POSITIVE.length; index++) {
            if (keys.isDown(POSITIVE[index]) || keys.isDown(NEGATIVE[index]))
                return false;
        }
        return true;
    }

    private void flight(KeyboardState keys, boolean enabled) {
        long selected = inspection.getObservedId();
        SceneObject object = presentation.find(selected);
        int manualRequest = enabled ? (keys.isDown(KeyboardKey.F6) ? 1 : 0) - (keys.isDown(KeyboardKey.F7) ? 1 : 0) : 0;
        if (!editable(object) || object.snapshot().component(ConstructionSnapshot.class).orElseThrow().thruster() == null)
            manualRequest = 0;
        if (manual >= 0 && (manualRequest == 0 || manual != selected)) {
            if (send(new ConstructionRequest.Throttle(manual, null, 0))) {
                manual = -1;
                manualValue = 0;
            }
        }
        for (int i = 0; i < CHANNELS.length; i++) {
            int wanted = enabled ? axis(keys, i) : 0;
            if (wanted != queued[i] && send(new ConstructionRequest.Throttle(-1, CHANNELS[i], wanted)))
                queued[i] = wanted;
        }
        if (manualRequest != 0 && (manual < 0 || manualValue != manualRequest)) {
            if (send(new ConstructionRequest.Throttle(selected, null, manualRequest))) {
                manual = selected;
                manualValue = manualRequest;
            }
        }
    }

    private boolean editable(SceneObject object) {
        if (object == null)
            return false;
        var component = object.snapshot().component(ConstructionSnapshot.class).orElse(null);
        return component != null && component.owner() == session.owner();
    }

    private void request(ConstructionRequest.Edit edit) {
        if (pending != 0)
            return;
        if (send(edit)) {
            pending = sequence;
            pendingSeconds = 4;
            feedback = "Waiting for server";
        } else
            feedback = "Server queue is busy";
    }

    private boolean send(ConstructionRequest.Edit edit) { return sender.test(new ConstructionRequest(session.generation(), ++sequence, edit)); }

    private void updatePreview() {
        var renderer = renderables.renderer();
        if (renderer == null)
            return;
        if (ghost == null)
            renderer.clearPreview();
        else {
            Vec3 at = orbit ? VectorMath.add(position, session.orbitPosition().vector()) : position;
            renderer.setPreview(ghost, frame, at, rotation, rejected);
        }
    }

    private void cancelGhost() {
        ghost = null;
        moving = -1;
        if (renderables.renderer() != null)
            renderables.renderer().clearPreview();
    }

    private static int axis(KeyboardState keys, int index) { return (keys.isDown(POSITIVE[index]) ? 1 : 0) - (keys.isDown(NEGATIVE[index]) ? 1 : 0); }
    private boolean pressed(KeyboardState keys, KeyboardKey key) { return keys.isDown(key) && !held.contains(key); }
    private void track(KeyboardState keys, KeyboardKey key) { if (keys.isDown(key)) held.add(key); else held.remove(key); }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (session == null || width < 180 || height < 160)
            return;
        if (!build) {
            panel(graphics, 12, height - 40, 150, 26, "F2  Construction");
            return;
        }
        int y = Math.max(130, height - 198);
        int panelWidth = Math.min(width - 24, 500);
        panel(graphics, 12, y, panelWidth, 186, "Construction   F2 flight    1–6 part    N preview");
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clipRect(12, y, panelWidth, 186);
            g.setColor(new Color(212, 226, 238));
            int text = y + 35;
            g.drawString("1 Beam   2 Plate   3 Block   4 Sphere   5 Thruster   6 Strut", 22, text);
            g.drawString("F selected frame    G orbit site    0 universe    M move", 22, text += 16);
            g.drawString("WASD/QE move    IK/JL/UO rotate    Enter confirm    Esc cancel", 22, text += 16);
            g.drawString("T mark    P point    H hinge    R rigid    Y detach    Delete remove", 22, text += 16);
            g.drawString("C bind   V reverse input  B direction   −/+ thrust   F6/F7 in flight", 22, text += 16);
            String mode = orbit ? "orbit site" : "#" + frame;
            String snapText = snap ? INCREMENTS[increment] + " m / 15°" : "off";
            g.drawString(String.format(Locale.ROOT, "%s   Frame %s   Snap %s [X, brackets]", preset.label(), mode, snapText), 22, text += 16);
            g.drawString(String.format(Locale.ROOT, "Local offset %.3f, %.3f, %.3f  |  Marked #%d", position.x, position.y, position.z, marked), 22, text += 16);
            var selected = presentation.find(inspection.getObservedId());
            if (selected != null)
                drawSelection(g, selected, text += 16);
            g.setColor(rejected ? new Color(255, 140, 120) : new Color(114, 227, 190));
            g.drawString(feedback, 22, y + 175);
        } finally {
            g.dispose();
        }
    }

    private static void drawSelection(Graphics2D graphics, SceneObject selected, int y) {
        var component = selected.snapshot().component(ConstructionSnapshot.class).orElse(null);
        if (component == null)
            return;
        var force = component.thruster();
        if (force == null)
            graphics.drawString("Selected #" + selected.id() + "    " + component.links().size() + " attachment points", 22, y);
        else {
            var binding = force.binding();
            String input = binding == null ? "unbound" : binding.channel().name() + (binding.polarity() == 1 ? " +" : " −");
            Vec3 direction = force.direction().vector();
            graphics.drawString(String.format(Locale.ROOT, "Thruster #%d  %s   (%.1f, %.1f, %.1f)   %.0f N", selected.id(), input, direction.x, direction.y, direction.z, force.maximumForce()), 22, y);
        }
    }

    private static void panel(Graphics2D graphics, int x, int y, int width, int height, String title) {
        graphics.setColor(new Color(15, 23, 36, 236));
        graphics.fillRoundRect(x, y, width, height, 10, 10);
        graphics.setColor(new Color(124, 234, 204));
        graphics.drawString(title, x + 10, y + 17);
    }
}
