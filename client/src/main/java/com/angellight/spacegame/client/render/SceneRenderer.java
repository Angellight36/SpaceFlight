package com.angellight.spacegame.client.render;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.physics.SpatialTransform;
import com.angellight.spacegame.math.Vec3;

/** A small perspective rasterizer for published component meshes. All buffers belong to the client. */
public final class SceneRenderer {
    private BufferedImage image;
    private int[] pixels = new int[0];
    private double[] depth = new double[0];
    private long[] ids = new long[0];
    private double[] transformed = new double[0];
    private final double[] cx = new double[4], cy = new double[4], cz = new double[4];
    private final double[] ix = new double[3], iy = new double[3], iz = new double[3];
    private final double[] sx = new double[4], sy = new double[4], izer = new double[4];
    private final Vec3 focus = new Vec3(0, 0, 0), position = new Vec3(0, 0, 0), temp = new Vec3(0, 0, 0);
    private final Quaternion cameraRotation = new Quaternion(), inverse = new Quaternion(), objectRotation = new Quaternion(), viewRotation = new Quaternion();
    private final SpatialTransform relative = new SpatialTransform();
    private final Quaternion anchorToView = new Quaternion(), previewOrientation = new Quaternion();
    private final Vec3 centerOffset = new Vec3(0, 0, 0), previewPosition = new Vec3(0, 0, 0);
    private Geometry previewGeometry;
    private TriangleMesh previewMesh;
    private long previewFrame;
    private int previewColor;
    private int width, height;
    private double near;
    private boolean debug;
    private long selected = -1;

    public void setDebug(boolean enabled) { debug = enabled; }
    public void setSelected(long id) { selected = id; }

    /** Updates a view-only placement ghost. Its triangles never write IDs or physics state. */
    public void setPreview(Geometry geometry, long frame, Vec3 position, Quaternion orientation, boolean rejected) {
        if (geometry != null && !geometry.equals(previewGeometry)) previewMesh = TriangleMesh.build(geometry);
        previewGeometry = geometry;
        previewFrame = frame;
        previewPosition.set(position);
        previewOrientation.set(orientation);
        previewColor = rejected ? 0xffee6558 : 0xff65e6bb;
    }

    public void clearPreview() { previewGeometry = null; }

    public void render(RenderableRegistry objects, Camera camera, int width, int height) {
        if (width <= 0 || height <= 0) return;
        resize(width, height);
        Arrays.fill(pixels, 0xff090e19);
        Arrays.fill(depth, 0);
        Arrays.fill(ids, -1);
        camera.copyLocalFocus(focus);
        camera.getOrientation(cameraRotation);
        cameraRotation.inverse(inverse);
        SceneFrames frames = objects.frames();
        long anchor = camera.anchor();
        if (frames.resolve(anchor, SceneFrames.ROOT, relative)) {
            relative.getRotation(objectRotation);
            Quaternion.multiply(inverse, objectRotation, anchorToView);
        } else anchorToView.set(inverse);
        double distance = camera.distance();
        near = Math.max(1e-9, distance * 1e-5);
        for (Renderable value : objects) {
            SceneObject object = (SceneObject) value;
            var visual = object.visual();
            if (visual == null || object.mesh() == null || !objectPose(frames, object, anchor, distance)) continue;
            double ox = position.x, oy = position.y, oz = position.z;
            double radius = visual.geometry().boundingRadius() + centerOffset.length();
            boolean tiny = oz > near && radius * Camera.FOCAL_PIXELS / oz < 2 && visual.foreground();
            object.setRasterPose(ox, oy, oz, viewRotation, !tiny);
            if (tiny) marker(ox, oy, oz, object.id(), visual.argb());
            else if (oz + radius >= near) drawMesh(object.mesh(), visual.centerOfMass(), ox, oy, oz, visual.argb(), object.id());
        }
        if (debug || selected >= 0) {
            for (Renderable value : objects) {
                SceneObject object = (SceneObject) value;
                if (object.visual() == null || (!debug && object.id() != selected)) continue;
                if (objectPose(frames, object, anchor, distance)) debugObject(object, position.x, position.y, position.z);
            }
        }
        if (previewGeometry != null && frames.resolve(previewFrame, anchor, relative)) {
            relative.transformPosition(previewPosition, position);
            relative.transformOrientation(previewOrientation, objectRotation);
            toView(distance);
            drawMesh(previewMesh, Point.ORIGIN, position.x, position.y, position.z, previewColor, -1);
        }
    }

    private boolean objectPose(SceneFrames frames, SceneObject object, long anchor, double distance) {
        if (!frames.resolve(object.id(), anchor, relative)) return false;
        object.center(centerOffset);
        relative.transformPosition(centerOffset, position);
        relative.getRotation(objectRotation);
        toView(distance);
        return true;
    }

    private void toView(double distance) {
        position.set(position.x - focus.x, position.y - focus.y, position.z - focus.z);
        anchorToView.rotate(position, position);
        position.z += distance;
        Quaternion.multiply(anchorToView, objectRotation, viewRotation);
    }

    private void drawMesh(TriangleMesh mesh, Point center, double ox, double oy, double oz, int color, long id) {
        if (transformed.length < mesh.vertices.length) transformed = new double[mesh.vertices.length];
        for (int i = 0; i < mesh.vertices.length; i += 3) {
            temp.set(mesh.vertices[i] - center.x(), mesh.vertices[i + 1] - center.y(), mesh.vertices[i + 2] - center.z());
            viewRotation.rotate(temp, temp);
            transformed[i] = ox + temp.x;
            transformed[i + 1] = oy + temp.y;
            transformed[i + 2] = oz + temp.z;
        }
        for (int i = 0; i < mesh.faces.length; i += 3) {
            for (int j = 0; j < 3; j++) {
                int index = mesh.faces[i + j] * 3;
                ix[j] = transformed[index];
                iy[j] = transformed[index + 1];
                iz[j] = transformed[index + 2];
            }
            if (id < 0) {
                for (int j = 0; j < 3; j++) {
                    int k = (j + 1) % 3;
                    line(ix[j], iy[j], iz[j], ix[k], iy[k], iz[k], color);
                }
            } else triangle(color, id);
        }
    }

    private void debugObject(SceneObject object, double ox, double oy, double oz) {
        var visual = object.visual();
        double size = Math.max(visual.geometry().boundingRadius() * 0.6, 0.1);
        axis(ox, oy, oz, size, 0, 0, 0xffef5555);
        axis(ox, oy, oz, 0, size, 0, 0xff62d777);
        axis(ox, oy, oz, 0, 0, size, 0xff5e9cff);
        for (var connection : visual.connections()) {
            temp.set(connection.x(), connection.y(), connection.z());
            viewRotation.rotate(temp, temp);
            double x = ox + temp.x, y = oy + temp.y, z = oz + temp.z;
            double r = size * 0.04;
            line(x - r, y, z, x + r, y, z, 0xfff2e65c);
            line(x, y - r, z, x, y + r, z, 0xfff2e65c);
        }
        var force = object.snapshot().physics().appliedForce();
        temp.set(force.x(), force.y(), force.z());
        double length = temp.length();
        if (length > 0) {
            temp.set(temp.x * size / length, temp.y * size / length, temp.z * size / length);
            inverse.rotate(temp, temp);
            line(ox, oy, oz, ox + temp.x, oy + temp.y, oz + temp.z, 0xffef80e3);
        }
        for (var emitter : visual.emitters()) {
            var mount = emitter.mount();
            var direction = emitter.direction();
            temp.set(mount.x(), mount.y(), mount.z());
            viewRotation.rotate(temp, temp);
            double x = ox + temp.x, y = oy + temp.y, z = oz + temp.z;
            temp.set(-direction.x() * size, -direction.y() * size, -direction.z() * size);
            viewRotation.rotate(temp, temp);
            line(x, y, z, x + temp.x, y + temp.y, z + temp.z, 0xffffb24a);
        }
    }

    private void resize(int w, int h) {
        if (width == w && height == h) return;
        width = w; height = h;
        image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        depth = new double[w * h]; ids = new long[w * h];
    }

    public void draw(Graphics2D graphics) { if (image != null) graphics.drawImage(image, 0, 0, null); }
    public long pick(int x, int y) { return x < 0 || y < 0 || x >= width || y >= height ? -1 : ids[y * width + x]; }

    /** Reconstructs the last rendered surface hit in component-local coordinates. */
    public Vec3 pickSurface(SceneObject object, int x, int y) {
        if (object == null || pick(x, y) != object.id()) return null;
        double z = 1 / depth[y * width + x];
        return object.rasterPoint((x + 0.5 - width * 0.5) * z / Camera.FOCAL_PIXELS, (height * 0.5 - y - 0.5) * z / Camera.FOCAL_PIXELS, z);
    }

    private void triangle(int color, long id) {
        double ax = ix[1] - ix[0], ay = iy[1] - iy[0], az = iz[1] - iz[0];
        double bx = ix[2] - ix[0], by = iy[2] - iy[0], bz = iz[2] - iz[0];
        double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (!(length > 0)) return;
        double lighting = 0.27 + 0.73 * Math.abs((-0.35 * nx + 0.55 * ny - 0.76 * nz) / length);
        int shaded = shade(color, Math.min(1, lighting));
        int count = 0;
        for (int i = 0, previous = 2; i < 3; previous = i++) {
            boolean a = iz[previous] >= near, b = iz[i] >= near;
            if (a != b) {
                double t = (near - iz[previous]) / (iz[i] - iz[previous]);
                cx[count] = ix[previous] + t * (ix[i] - ix[previous]);
                cy[count] = iy[previous] + t * (iy[i] - iy[previous]);
                cz[count++] = near;
            }
            if (b) { cx[count] = ix[i]; cy[count] = iy[i]; cz[count++] = iz[i]; }
        }
        if (count < 3) return;
        for (int i = 0; i < count; i++) {
            izer[i] = 1 / cz[i];
            sx[i] = width * 0.5 + Camera.FOCAL_PIXELS * cx[i] * izer[i];
            sy[i] = height * 0.5 - Camera.FOCAL_PIXELS * cy[i] * izer[i];
        }
        for (int i = 1; i < count - 1; i++) raster(0, i, i + 1, shaded, id);
    }

    private static int shade(int color, double light) {
        return 0xff000000 | ((int) (((color >> 16) & 255) * light) << 16) | ((int) (((color >> 8) & 255) * light) << 8) | (int) ((color & 255) * light);
    }

    private void raster(int a, int b, int c, int color, long id) {
        double x0 = sx[a], y0 = sy[a], x1 = sx[b], y1 = sy[b], x2 = sx[c], y2 = sy[c];
        double area = edge(x0, y0, x1, y1, x2, y2);
        if (!Double.isFinite(area) || Math.abs(area) < 1e-12) return;
        int left = (int) Math.max(0, Math.ceil(Math.min(x0, Math.min(x1, x2)) - 0.5));
        int right = (int) Math.min(width - 1, Math.floor(Math.max(x0, Math.max(x1, x2)) - 0.5));
        int top = (int) Math.max(0, Math.ceil(Math.min(y0, Math.min(y1, y2)) - 0.5));
        int bottom = (int) Math.min(height - 1, Math.floor(Math.max(y0, Math.max(y1, y2)) - 0.5));
        for (int y = top; y <= bottom; y++) for (int x = left; x <= right; x++) {
            double u = edge(x1, y1, x2, y2, x + 0.5, y + 0.5) / area;
            double v = edge(x2, y2, x0, y0, x + 0.5, y + 0.5) / area;
            double w = 1 - u - v;
            if (u < 0 || v < 0 || w < 0) continue;
            double z = u * izer[a] + v * izer[b] + w * izer[c];
            int index = y * width + x;
            if (z > depth[index]) { depth[index] = z; pixels[index] = color; ids[index] = id; }
        }
    }

    private static double edge(double ax, double ay, double bx, double by, double x, double y) {
        return (x - ax) * (by - ay) - (y - ay) * (bx - ax);
    }

    private void marker(double x, double y, double z, long id, int color) {
        int px = (int) (width * 0.5 + Camera.FOCAL_PIXELS * x / z);
        int py = (int) (height * 0.5 - Camera.FOCAL_PIXELS * y / z);
        if (px < -3 || py < -3 || px >= width + 3 || py >= height + 3) return;
        for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
            int xx = px + dx, yy = py + dy;
            if (dx * dx + dy * dy > 5 || xx < 0 || yy < 0 || xx >= width || yy >= height) continue;
            int index = yy * width + xx;
            if (1 / z > depth[index]) { depth[index] = 1 / z; pixels[index] = color; ids[index] = id; }
        }
    }

    private void axis(double x, double y, double z, double dx, double dy, double dz, int color) {
        temp.set(dx, dy, dz);
        viewRotation.rotate(temp, temp);
        line(x, y, z, x + temp.x, y + temp.y, z + temp.z, color);
    }

    private void line(double ax, double ay, double az, double bx, double by, double bz, int color) {
        if (az < near && bz < near) return;
        if (az < near) {
            double t = (near - az) / (bz - az);
            ax += t * (bx - ax); ay += t * (by - ay); az = near;
        } else if (bz < near) {
            double t = (near - bz) / (az - bz);
            bx += t * (ax - bx); by += t * (ay - by); bz = near;
        }
        double x0 = width * 0.5 + Camera.FOCAL_PIXELS * ax / az, y0 = height * 0.5 - Camera.FOCAL_PIXELS * ay / az;
        double x1 = width * 0.5 + Camera.FOCAL_PIXELS * bx / bz, y1 = height * 0.5 - Camera.FOCAL_PIXELS * by / bz;
        double dx = x1 - x0, dy = y1 - y0;
        double lo = 0, hi = 1;
        for (int i = 0; i < 4; i++) {
            double p = i == 0 ? -dx : i == 1 ? dx : i == 2 ? -dy : dy;
            double q = i == 0 ? x0 : i == 1 ? width - 1 - x0 : i == 2 ? y0 : height - 1 - y0;
            if (p == 0) { if (q < 0) return; }
            else if (p < 0) lo = Math.max(lo, q / p);
            else hi = Math.min(hi, q / p);
            if (lo > hi) return;
        }
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) * (hi - lo)));
        for (int i = 0; i <= steps; i++) {
            double t = lo + (hi - lo) * i / steps;
            int x = (int) Math.round(x0 + dx * t), y = (int) Math.round(y0 + dy * t);
            if (x < 0 || y < 0 || x >= width || y >= height) continue;
            int index = y * width + x;
            double z = (1 - t) / az + t / bz;
            if (z >= depth[index] * 0.999) pixels[index] = color;
        }
    }
}
