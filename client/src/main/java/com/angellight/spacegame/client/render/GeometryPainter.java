package com.angellight.spacegame.client.render;

import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.util.List;

import com.angellight.engine.render.primitive.CircleRenderer;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;

/** Draws local geometry in the camera's world coordinate system without involving gameplay entities. */
final class GeometryPainter {
    private GeometryPainter() { }

    /** Fills a shape at a camera-relative position and rotation, recursively composing compound parts. */
    static void fill(Graphics2D graphics, Geometry geometry, double x, double y, double cos, double sin) {
        if (geometry instanceof Circle circle) {
            CircleRenderer.fill(graphics, x, y, circle.radius());
        } else if (geometry instanceof ConvexPolygon polygon) {
            graphics.fill(path(polygon.vertices(), x, y, cos, sin));
        } else if (geometry instanceof OrientedBox box) {
            graphics.fill(path(box.vertices(), x, y, cos, sin));
        } else if (geometry instanceof CompoundGeometry compound) {
            for (var part : compound.parts()) {
                double partCos = Math.cos(part.angle());
                double partSin = Math.sin(part.angle());
                fill(graphics, part.geometry(), x + part.x() * cos - part.y() * sin, y + part.x() * sin + part.y() * cos, cos * partCos - sin * partSin, sin * partCos + cos * partSin);
            }
        } else {
            throw new IllegalArgumentException("Unsupported visual geometry " + geometry.getClass().getSimpleName());
        }
    }

    private static Path2D.Double path(List<Point> vertices, double x, double y, double cos, double sin) {
        Path2D.Double path = new Path2D.Double();
        Point first = vertices.get(0);
        path.moveTo(x + cos * first.x() - sin * first.y(), y + sin * first.x() + cos * first.y());
        for (int index = 1; index < vertices.size(); index++) {
            Point point = vertices.get(index);
            path.lineTo(x + cos * point.x() - sin * point.y(), y + sin * point.x() + cos * point.y());
        }
        path.closePath();
        return path;
    }
}
