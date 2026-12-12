package com.angellight.spacegame.collision;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.physics.SpatialTransform;

/**
 * Detects current contacts for circles, boxes, convex polygons and compounds of those shapes.
 * Narrow-phase work is done in the first body's local axes. Contact tolerance is the larger of 1e-9 meters and
 * 1e-12 times the pair's combined bounding radius. Unsupported geometry and overlaps hidden entirely on compound
 * internal boundaries are reported when a pair reaches narrow phase.
 */
public final class CollisionDetector {
    private static final double ABSOLUTE_CONTACT_TOLERANCE = 1e-9;
    private static final double RELATIVE_CONTACT_TOLERANCE = 1e-12;
    private static final double NORMAL_MERGE_TOLERANCE = 1e-10;

    private final Registry<Collidable> collidables;
    private final IdentityRegistry identities;

    public CollisionDetector(Registry<Collidable> collidables, IdentityRegistry identities) {
        this.collidables = Objects.requireNonNull(collidables, "collidables");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /** Returns one result per overlapping unordered pair, in registry order, without modifying either body. */
    public List<CollisionPair> detect() {
        List<ColliderState> states = captureColliders();
        List<CollisionPair> collisions = new ArrayList<>();
        SpatialTransform pairTransform = new SpatialTransform();
        Vec2 separation = new Vec2(0, 0);
        Angle2D heading = new Angle2D();
        for (int firstIndex = 0; firstIndex < states.size(); firstIndex++) {
            ColliderState first = states.get(firstIndex);
            for (int secondIndex = firstIndex + 1; secondIndex < states.size(); secondIndex++) {
                ColliderState second = states.get(secondIndex);
                if (first.body == second.body) {
                    continue;
                }
                ReferenceFrameTransform.resolveSpatial(second.body, first.body, identities, pairTransform);
                pairTransform.getTranslation(separation);
                double radiusSum = first.boundingRadius + second.boundingRadius;
                if (!Double.isFinite(radiusSum)) {
                    throw new IllegalArgumentException("Combined collider bounding radius must be finite");
                }
                double tolerance = contactTolerance(first.boundingRadius, second.boundingRadius);
                if (Math.hypot(separation.x, separation.y) > radiusSum + tolerance) {
                    continue;
                }
                pairTransform.getRotation(heading);
                Pose secondToFirst = new Pose(separation.x, separation.y, heading.getCos(), heading.getSin());
                List<ConvexPiece> firstPieces = flatten(first.geometry);
                List<ConvexPiece> secondPieces = transformPieces(flatten(second.geometry), secondToFirst);
                List<List<Contact>> regions = new ArrayList<>();
                boolean onlyInternalContacts = false;
                for (ConvexPiece firstPiece : firstPieces) {
                    for (ConvexPiece secondPiece : secondPieces) {
                        List<Contact> contacts = collideConvex(firstPiece, secondPiece, first.body, second.body, tolerance);
                        List<Contact> externalContacts = retainExternalContacts(contacts, first.geometry, second.geometry, secondToFirst, tolerance);
                        if (!externalContacts.isEmpty()) {
                            regions.add(externalContacts);
                        } else if (!contacts.isEmpty()) {
                            onlyInternalContacts = true;
                        }
                    }
                }
                List<Contact> contacts = mergeContactRegions(regions, secondToFirst, tolerance);
                if (!contacts.isEmpty()) {
                    collisions.add(new CollisionPair(first.body, second.body, contacts));
                } else if (onlyInternalContacts) {
                    throw new UnsupportedOperationException("Overlapping geometry is contained behind compound boundaries; an external contact manifold cannot be selected reliably");
                }
            }
        }
        return List.copyOf(collisions);
    }

    private List<ColliderState> captureColliders() {
        List<ColliderState> states = new ArrayList<>();
        for (Collidable body : collidables) {
            Collider collider = Objects.requireNonNull(body.getCollider(), "collider");
            Geometry geometry = Objects.requireNonNull(collider.getGeometry(), "collider geometry");
            double boundingRadius = geometry.boundingRadius();
            if (!(boundingRadius > 0) || !Double.isFinite(boundingRadius)) {
                throw new IllegalArgumentException("Collider geometry must have a positive finite bounding radius");
            }
            states.add(new ColliderState(body, geometry, boundingRadius));
        }
        return states;
    }

    private static double contactTolerance(double firstRadius, double secondRadius) {
        return Math.max(ABSOLUTE_CONTACT_TOLERANCE, (firstRadius + secondRadius) * RELATIVE_CONTACT_TOLERANCE);
    }

    private static List<ConvexPiece> transformPieces(List<ConvexPiece> pieces, Pose transform) {
        List<ConvexPiece> transformed = new ArrayList<>();
        double cos = transform.cos;
        double sin = transform.sin;
        for (ConvexPiece piece : pieces) {
            double x = transform.x + cos * piece.x - sin * piece.y;
            double y = transform.y + sin * piece.x + cos * piece.y;
            transformed.add(new ConvexPiece(piece.geometry, x, y, cos * piece.cos - sin * piece.sin, sin * piece.cos + cos * piece.sin));
        }
        return transformed;
    }

    private static List<ConvexPiece> flatten(Geometry geometry) {
        List<ConvexPiece> pieces = new ArrayList<>();
        flatten(geometry, 0, 0, 0, pieces);
        return pieces;
    }

    private static void flatten(Geometry geometry, double x, double y, double angle, List<ConvexPiece> pieces) {
        if (geometry instanceof CompoundGeometry compound) {
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            for (CompoundGeometry.Part part : compound.parts()) {
                double partX = x + cos * part.x() - sin * part.y();
                double partY = y + sin * part.x() + cos * part.y();
                flatten(part.geometry(), partX, partY, angle + part.angle(), pieces);
            }
            return;
        }
        if (!(geometry instanceof Circle) && !(geometry instanceof OrientedBox) && !(geometry instanceof ConvexPolygon)) {
            throw new UnsupportedOperationException("Collision detection does not support " + geometry.getClass().getName());
        }
        pieces.add(new ConvexPiece(geometry, x, y, Math.cos(angle), Math.sin(angle)));
    }

    private static List<Contact> collideConvex(ConvexPiece first, ConvexPiece second, Collidable firstBody, Collidable secondBody, double tolerance) {
        if (first.geometry instanceof Circle firstCircle && second.geometry instanceof Circle secondCircle) {
            return collideCircles(first, firstCircle, second, secondCircle, firstBody, secondBody, tolerance);
        }
        List<Point> firstVertices = polygonVertices(first);
        List<Point> secondVertices = polygonVertices(second);
        List<Vec2> axes = new ArrayList<>();
        addPolygonAxes(firstVertices, axes);
        addPolygonAxes(secondVertices, axes);
        if (first.geometry instanceof Circle) {
            addCircleVertexAxis(first, secondVertices, axes);
        }
        if (second.geometry instanceof Circle) {
            addCircleVertexAxis(second, firstVertices, axes);
        }
        AxisResult minimum = null;
        double tieDirection = firstBody.getID().getValue() < secondBody.getID().getValue() ? 1 : -1;
        for (Vec2 axis : axes) {
            AxisResult result = testAxis(first, second, firstVertices, secondVertices, axis, tieDirection, tolerance);
            if (result.separated) {
                return List.of();
            }
            if (minimum == null || result.depth < minimum.depth) {
                minimum = result;
            }
        }
        if (minimum == null) {
            throw new IllegalStateException("A convex collider pair produced no separating axes");
        }
        if (first.geometry instanceof Circle || second.geometry instanceof Circle) {
            return circlePolygonContact(first, second, firstVertices, secondVertices, minimum.normal, tolerance);
        }
        return polygonPolygonContacts(firstVertices, secondVertices, minimum.normal, tolerance);
    }

    private static List<Contact> collideCircles(ConvexPiece first, Circle firstCircle, ConvexPiece second, Circle secondCircle, Collidable firstBody, Collidable secondBody, double tolerance) {
        double dx = second.x - first.x;
        double dy = second.y - first.y;
        double distance = Math.hypot(dx, dy);
        double depth = firstCircle.radius() + secondCircle.radius() - distance;
        if (depth < -tolerance) {
            return List.of();
        }
        double nx;
        double ny;
        if (distance <= tolerance) {
            double direction = firstBody.getID().getValue() < secondBody.getID().getValue() ? 1 : -1;
            nx = direction;
            ny = 0;
        } else {
            nx = dx / distance;
            ny = dy / distance;
        }
        Vec2 normal = new Vec2(nx, ny);
        Vec2 firstPoint = new Vec2(first.x + nx * firstCircle.radius(), first.y + ny * firstCircle.radius());
        Vec2 secondPoint = new Vec2(second.x - nx * secondCircle.radius(), second.y - ny * secondCircle.radius());
        return List.of(new Contact(firstPoint, secondPoint, normal, Math.max(0, depth)));
    }

    private static void addPolygonAxes(List<Point> vertices, List<Vec2> axes) {
        for (int index = 0; index < vertices.size(); index++) {
            Point first = vertices.get(index);
            Point second = vertices.get((index + 1) % vertices.size());
            double edgeX = second.x() - first.x();
            double edgeY = second.y() - first.y();
            double length = Math.hypot(edgeX, edgeY);
            axes.add(new Vec2(edgeY / length, -edgeX / length));
        }
    }

    private static void addCircleVertexAxis(ConvexPiece circle, List<Point> vertices, List<Vec2> axes) {
        Point closest = null;
        double closestDistance = Double.POSITIVE_INFINITY;
        for (Point vertex : vertices) {
            double dx = vertex.x() - circle.x;
            double dy = vertex.y() - circle.y;
            double distance = Math.hypot(dx, dy);
            if (distance < closestDistance) {
                closest = vertex;
                closestDistance = distance;
            }
        }
        if (closest == null) {
            throw new IllegalArgumentException("Circle and polygon coordinates exceed the supported finite range");
        }
        if (closestDistance > 0) {
            double dx = closest.x() - circle.x;
            double dy = closest.y() - circle.y;
            double length = Math.hypot(dx, dy);
            axes.add(new Vec2(dx / length, dy / length));
        }
    }

    private static AxisResult testAxis(ConvexPiece first, ConvexPiece second, List<Point> firstVertices, List<Point> secondVertices, Vec2 axis, double tieDirection, double tolerance) {
        Interval firstProjection = project(first, firstVertices, axis);
        Interval secondProjection = project(second, secondVertices, axis);
        double positiveDepth = firstProjection.maximum - secondProjection.minimum;
        double negativeDepth = secondProjection.maximum - firstProjection.minimum;
        if (positiveDepth < -tolerance || negativeDepth < -tolerance) {
            return AxisResult.noOverlap();
        }
        double positive = Math.max(0, positiveDepth);
        double negative = Math.max(0, negativeDepth);
        if (positive < negative) {
            return new AxisResult(false, positive, axis);
        }
        if (negative < positive) {
            return new AxisResult(false, negative, new Vec2(-axis.x, -axis.y));
        }
        return new AxisResult(false, positive, new Vec2(axis.x * tieDirection, axis.y * tieDirection));
    }

    private static Interval project(ConvexPiece piece, List<Point> vertices, Vec2 axis) {
        if (piece.geometry instanceof Circle circle) {
            double center = piece.x * axis.x + piece.y * axis.y;
            return new Interval(center - circle.radius(), center + circle.radius());
        }
        double minimum = Double.POSITIVE_INFINITY;
        double maximum = Double.NEGATIVE_INFINITY;
        for (Point vertex : vertices) {
            double projection = vertex.x() * axis.x + vertex.y() * axis.y;
            minimum = Math.min(minimum, projection);
            maximum = Math.max(maximum, projection);
        }
        return new Interval(minimum, maximum);
    }

    private static List<Contact> circlePolygonContact(ConvexPiece first, ConvexPiece second, List<Point> firstVertices, List<Point> secondVertices, Vec2 normal, double tolerance) {
        List<Contact> contacts = new ArrayList<>();
        if (first.geometry instanceof Circle circle) {
            Vec2 circleCenter = new Vec2(first.x, first.y);
            Vec2 circlePoint = new Vec2(first.x + normal.x * circle.radius(), first.y + normal.y * circle.radius());
            Vec2 polygonPoint = polygonSupportPoint(secondVertices, -normal.x, -normal.y, circleCenter, tolerance);
            double depth = dot(subtract(circlePoint, polygonPoint), normal);
            if (depth >= -tolerance) {
                contacts.add(new Contact(circlePoint, polygonPoint, normal, Math.max(0, depth)));
            }
        } else {
            Circle circle = (Circle) second.geometry;
            Vec2 circleCenter = new Vec2(second.x, second.y);
            Vec2 polygonPoint = polygonSupportPoint(firstVertices, normal.x, normal.y, circleCenter, tolerance);
            Vec2 circlePoint = new Vec2(second.x - normal.x * circle.radius(), second.y - normal.y * circle.radius());
            double depth = dot(subtract(polygonPoint, circlePoint), normal);
            if (depth >= -tolerance) {
                contacts.add(new Contact(polygonPoint, circlePoint, normal, Math.max(0, depth)));
            }
        }
        return contacts;
    }

    private static Vec2 polygonSupportPoint(List<Point> vertices, double nx, double ny, Vec2 toward, double tolerance) {
        double support = Double.NEGATIVE_INFINITY;
        for (Point vertex : vertices) {
            support = Math.max(support, vertex.x() * nx + vertex.y() * ny);
        }
        double tx = -ny;
        double ty = nx;
        double minimumTangent = Double.POSITIVE_INFINITY;
        double maximumTangent = Double.NEGATIVE_INFINITY;
        for (Point vertex : vertices) {
            if (Math.abs(vertex.x() * nx + vertex.y() * ny - support) <= tolerance) {
                double tangent = vertex.x() * tx + vertex.y() * ty;
                minimumTangent = Math.min(minimumTangent, tangent);
                maximumTangent = Math.max(maximumTangent, tangent);
            }
        }
        double target = toward.x * tx + toward.y * ty;
        double tangent = Math.max(minimumTangent, Math.min(maximumTangent, target));
        return new Vec2(nx * support + tx * tangent, ny * support + ty * tangent);
    }

    private static List<Contact> polygonPolygonContacts(List<Point> firstVertices, List<Point> secondVertices, Vec2 normal, double tolerance) {
        Face firstFace = bestFace(firstVertices, normal.x, normal.y);
        Face secondFace = bestFace(secondVertices, -normal.x, -normal.y);
        boolean referenceIsFirst = dot(firstFace.normal, normal) >= dot(secondFace.normal, new Vec2(-normal.x, -normal.y));
        List<Point> referenceVertices = referenceIsFirst ? firstVertices : secondVertices;
        List<Point> incidentVertices = referenceIsFirst ? secondVertices : firstVertices;
        Vec2 referenceNormal = referenceIsFirst ? normal : new Vec2(-normal.x, -normal.y);
        Face referenceFace = referenceIsFirst ? firstFace : secondFace;
        Face incidentFace = bestFace(incidentVertices, -referenceNormal.x, -referenceNormal.y);
        Point referenceStart = referenceVertices.get(referenceFace.index);
        Point referenceEnd = referenceVertices.get((referenceFace.index + 1) % referenceVertices.size());
        Point incidentStart = incidentVertices.get(incidentFace.index);
        Point incidentEnd = incidentVertices.get((incidentFace.index + 1) % incidentVertices.size());
        double edgeX = referenceEnd.x() - referenceStart.x();
        double edgeY = referenceEnd.y() - referenceStart.y();
        double edgeLength = Math.hypot(edgeX, edgeY);
        double tangentX = edgeX / edgeLength;
        double tangentY = edgeY / edgeLength;
        double sideA = referenceStart.x() * tangentX + referenceStart.y() * tangentY;
        double sideB = referenceEnd.x() * tangentX + referenceEnd.y() * tangentY;
        double minimumSide = Math.min(sideA, sideB);
        double maximumSide = Math.max(sideA, sideB);
        List<Vec2> clipped = clipSegmentToRange(new Vec2(incidentStart.x(), incidentStart.y()), new Vec2(incidentEnd.x(), incidentEnd.y()), tangentX, tangentY, minimumSide, maximumSide, tolerance);
        double faceOffset = referenceStart.x() * referenceNormal.x + referenceStart.y() * referenceNormal.y;
        List<Contact> contacts = new ArrayList<>();
        for (Vec2 point : clipped) {
            double separation = point.x * referenceNormal.x + point.y * referenceNormal.y - faceOffset;
            if (separation > tolerance) {
                continue;
            }
            Vec2 projected = new Vec2(point.x - referenceNormal.x * separation, point.y - referenceNormal.y * separation);
            Vec2 firstPoint = referenceIsFirst ? projected : point;
            Vec2 secondPoint = referenceIsFirst ? point : projected;
            addUniqueContact(contacts, new Contact(firstPoint, secondPoint, normal, Math.max(0, -separation)), tolerance);
        }
        if (!contacts.isEmpty()) {
            return contacts;
        }
        Vec2 firstSupport = polygonSupportPoint(firstVertices, normal.x, normal.y, new Vec2(0, 0), tolerance);
        Vec2 secondSupport = polygonSupportPoint(secondVertices, -normal.x, -normal.y, new Vec2(0, 0), tolerance);
        double depth = dot(subtract(firstSupport, secondSupport), normal);
        return List.of(new Contact(firstSupport, secondSupport, normal, Math.max(0, depth)));
    }

    private static List<Vec2> clipSegmentToRange(Vec2 first, Vec2 second, double tangentX, double tangentY, double minimum, double maximum, double tolerance) {
        double startProjection = first.x * tangentX + first.y * tangentY;
        double endProjection = second.x * tangentX + second.y * tangentY;
        double projectionDelta = endProjection - startProjection;
        if (projectionDelta == 0) {
            if (startProjection < minimum - tolerance || startProjection > maximum + tolerance) {
                return List.of();
            }
            return List.of(first, second);
        }
        double firstParameter = (minimum - startProjection) / projectionDelta;
        double secondParameter = (maximum - startProjection) / projectionDelta;
        double minimumParameter = Math.max(0, Math.min(firstParameter, secondParameter));
        double maximumParameter = Math.min(1, Math.max(firstParameter, secondParameter));
        double parameterTolerance = tolerance / Math.max(Math.hypot(second.x - first.x, second.y - first.y), tolerance);
        if (minimumParameter > maximumParameter + parameterTolerance) {
            return List.of();
        }
        minimumParameter = Math.max(0, Math.min(1, minimumParameter));
        maximumParameter = Math.max(0, Math.min(1, maximumParameter));
        Vec2 clippedFirst = new Vec2(first.x + (second.x - first.x) * minimumParameter, first.y + (second.y - first.y) * minimumParameter);
        if (maximumParameter - minimumParameter <= parameterTolerance) {
            return List.of(clippedFirst);
        }
        Vec2 clippedSecond = new Vec2(first.x + (second.x - first.x) * maximumParameter, first.y + (second.y - first.y) * maximumParameter);
        return List.of(clippedFirst, clippedSecond);
    }

    private static Face bestFace(List<Point> vertices, double nx, double ny) {
        int bestIndex = 0;
        double bestDot = Double.NEGATIVE_INFINITY;
        Vec2 bestNormal = null;
        for (int index = 0; index < vertices.size(); index++) {
            Point first = vertices.get(index);
            Point second = vertices.get((index + 1) % vertices.size());
            double edgeX = second.x() - first.x();
            double edgeY = second.y() - first.y();
            double length = Math.hypot(edgeX, edgeY);
            Vec2 faceNormal = new Vec2(edgeY / length, -edgeX / length);
            double alignment = faceNormal.x * nx + faceNormal.y * ny;
            if (alignment > bestDot) {
                bestDot = alignment;
                bestIndex = index;
                bestNormal = faceNormal;
            }
        }
        return new Face(bestIndex, bestNormal);
    }

    private static List<Point> polygonVertices(ConvexPiece piece) {
        List<Point> source;
        if (piece.geometry instanceof OrientedBox box) {
            source = box.vertices();
        } else if (piece.geometry instanceof ConvexPolygon polygon) {
            source = polygon.vertices();
        } else {
            return List.of();
        }
        double cos = piece.cos;
        double sin = piece.sin;
        List<Point> transformed = new ArrayList<>();
        for (Point point : source) {
            transformed.add(new Point(piece.x + cos * point.x() - sin * point.y(), piece.y + sin * point.x() + cos * point.y()));
        }
        return transformed;
    }

    private static List<Contact> retainExternalContacts(List<Contact> contacts, Geometry firstGeometry, Geometry secondGeometry, Pose secondToFirst, double tolerance) {
        List<Contact> external = new ArrayList<>();
        double firstOffset = boundaryOffset(tolerance);
        double secondOffset = boundaryOffset(tolerance);
        double cos = secondToFirst.cos;
        double sin = secondToFirst.sin;
        for (Contact contact : contacts) {
            Vec2 firstPoint = contact.firstPoint();
            Vec2 secondPoint = contact.secondPoint();
            Vec2 normal = contact.normal();
            if (firstGeometry instanceof CompoundGeometry && firstGeometry.contains(firstPoint.x + normal.x * firstOffset, firstPoint.y + normal.y * firstOffset)) {
                continue;
            }
            double offsetX = secondPoint.x - secondToFirst.x;
            double offsetY = secondPoint.y - secondToFirst.y;
            double secondX = cos * offsetX + sin * offsetY;
            double secondY = -sin * offsetX + cos * offsetY;
            double normalSecondX = cos * normal.x + sin * normal.y;
            double normalSecondY = -sin * normal.x + cos * normal.y;
            Vec2 outsideSecond = new Vec2(secondPoint.x - normalSecondX * secondOffset, secondPoint.y - normalSecondY * secondOffset);
            if (secondGeometry instanceof CompoundGeometry && secondGeometry.contains(outsideSecond.x, outsideSecond.y)) {
                continue;
            }
            external.add(new Contact(firstPoint, new Vec2(secondX, secondY), normal, contact.penetrationDepth()));
        }
        return external;
    }

    private static double boundaryOffset(double tolerance) {
        return Math.max(1e-12, tolerance * 2);
    }

    private static List<Contact> mergeContactRegions(List<List<Contact>> sourceRegions, Pose secondToFirst, double tolerance) {
        List<ContactRegion> regions = new ArrayList<>();
        for (List<Contact> contacts : sourceRegions) {
            ContactRegion merged = new ContactRegion(contacts, secondToFirst);
            int index = 0;
            while (index < regions.size()) {
                if (merged.canMerge(regions.get(index), tolerance)) {
                    merged.merge(regions.remove(index), secondToFirst);
                    index = 0;
                } else {
                    index++;
                }
            }
            regions.add(merged);
        }
        List<Contact> result = new ArrayList<>();
        for (ContactRegion region : regions) {
            result.addAll(region.extremeContacts(secondToFirst));
        }
        return result;
    }

    private static void addUniqueContact(List<Contact> contacts, Contact candidate, double tolerance) {
        for (Contact current : contacts) {
            Vec2 firstDifference = subtract(current.firstPoint(), candidate.firstPoint());
            Vec2 secondDifference = subtract(current.secondPoint(), candidate.secondPoint());
            if (Math.hypot(firstDifference.x, firstDifference.y) <= tolerance && Math.hypot(secondDifference.x, secondDifference.y) <= tolerance) {
                return;
            }
        }
        contacts.add(candidate);
    }

    private static Vec2 subtract(Vec2 first, Vec2 second) {
        return new Vec2(first.x - second.x, first.y - second.y);
    }

    private static double dot(Vec2 first, Vec2 second) {
        return first.x * second.x + first.y * second.y;
    }

    private static final class ColliderState {
        private final Collidable body;
        private final Geometry geometry;
        private final double boundingRadius;

        private ColliderState(Collidable body, Geometry geometry, double boundingRadius) {
            this.body = body;
            this.geometry = geometry;
            this.boundingRadius = boundingRadius;
        }
    }

    private static final class ContactRegion {
        private final List<Contact> contacts = new ArrayList<>();
        private Vec2 normal;
        private double minimumTangent;
        private double maximumTangent;
        private double normalPosition;

        private ContactRegion(List<Contact> contacts, Pose secondToFirst) {
            this.contacts.addAll(contacts);
            recalculate(secondToFirst);
        }

        private boolean canMerge(ContactRegion other, double tolerance) {
            if (dot(normal, other.normal) < 1 - NORMAL_MERGE_TOLERANCE) {
                return false;
            }
            if (Math.abs(normalPosition - other.normalPosition) > tolerance) {
                return false;
            }
            return other.minimumTangent <= maximumTangent + tolerance && minimumTangent <= other.maximumTangent + tolerance;
        }

        private void merge(ContactRegion other, Pose secondToFirst) {
            contacts.addAll(other.contacts);
            recalculate(secondToFirst);
        }

        private List<Contact> extremeContacts(Pose secondToFirst) {
            Contact minimum = contacts.get(0);
            Contact maximum = minimum;
            double minimumProjection = tangentProjection(minimum, secondToFirst);
            double maximumProjection = minimumProjection;
            for (int index = 1; index < contacts.size(); index++) {
                Contact contact = contacts.get(index);
                double projection = tangentProjection(contact, secondToFirst);
                if (projection < minimumProjection) {
                    minimum = contact;
                    minimumProjection = projection;
                }
                if (projection > maximumProjection) {
                    maximum = contact;
                    maximumProjection = projection;
                }
            }
            if (Math.abs(maximumProjection - minimumProjection) <= 1e-12) {
                return List.of(minimum);
            }
            return List.of(minimum, maximum);
        }

        private void recalculate(Pose secondToFirst) {
            normal = contacts.get(0).normal();
            Vec2 tangent = new Vec2(-normal.y, normal.x);
            minimumTangent = Double.POSITIVE_INFINITY;
            maximumTangent = Double.NEGATIVE_INFINITY;
            normalPosition = 0;
            for (Contact contact : contacts) {
                Vec2 midpoint = midpointInFirstFrame(contact, secondToFirst);
                double projection = dot(midpoint, tangent);
                minimumTangent = Math.min(minimumTangent, projection);
                maximumTangent = Math.max(maximumTangent, projection);
                normalPosition += dot(midpoint, normal);
            }
            normalPosition /= contacts.size();
        }

        private double tangentProjection(Contact contact, Pose secondToFirst) {
            Vec2 tangent = new Vec2(-normal.y, normal.x);
            return dot(midpointInFirstFrame(contact, secondToFirst), tangent);
        }
    }

    private static Vec2 midpointInFirstFrame(Contact contact, Pose secondToFirst) {
        Vec2 first = contact.firstPoint();
        Vec2 second = contact.secondPoint();
        double cos = secondToFirst.cos;
        double sin = secondToFirst.sin;
        double secondX = secondToFirst.x + cos * second.x - sin * second.y;
        double secondY = secondToFirst.y + sin * second.x + cos * second.y;
        return new Vec2((first.x + secondX) * 0.5, (first.y + secondY) * 0.5);
    }

    private record Pose(double x, double y, double cos, double sin) { }

    private record ConvexPiece(Geometry geometry, double x, double y, double cos, double sin) { }

    private record Interval(double minimum, double maximum) { }

    private record Face(int index, Vec2 normal) { }

    private record AxisResult(boolean separated, double depth, Vec2 normal) {
        private static AxisResult noOverlap() {
            return new AxisResult(true, 0, new Vec2(1, 0));
        }
    }
}
