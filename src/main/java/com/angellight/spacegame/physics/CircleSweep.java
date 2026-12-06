package com.angellight.spacegame.physics;

import java.util.Arrays;

/** Locates crossings of a circle by a straight or uniformly accelerated relative trajectory. */
final class CircleSweep {
    private CircleSweep() { }

    /** Returns the first positive crossing in the requested direction, or infinity. */
    static double crossing(double x, double y, double vx, double vy, double ax, double ay, double radius, double duration, boolean entering, double tolerance) {
        double dx = vx * duration;
        double dy = vy * duration;
        double qx = 0.5 * (ax * duration) * duration;
        double qy = 0.5 * (ay * duration) * duration;
        if (Math.max(Math.abs(qx), Math.abs(qy)) <= tolerance * 0.125) {
            return linear(x, y, vx, vy, radius, duration, entering);
        }

        double scale = Math.max(radius, Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.max(Math.max(Math.abs(dx), Math.abs(dy)), Math.max(Math.abs(qx), Math.abs(qy)))));
        x /= scale;
        y /= scale;
        radius /= scale;
        dx /= scale;
        dy /= scale;
        qx /= scale;
        qy /= scale;
        double distance = Math.hypot(x, y);
        if (!Double.isFinite(distance)) {
            throw new IllegalStateException("Swept trajectory cannot be represented");
        }
        double[] polynomial = {(distance - radius) * (distance + radius), 2 * (x * dx + y * dy), dx * dx + dy * dy + 2 * (x * qx + y * qy), 2 * (dx * qx + dy * qy), qx * qx + qy * qy};
        double[] roots = new double[4];
        int count = roots(polynomial, 4, 0, 1, roots);
        for (int i = 0; i < count; i++) {
            double t = roots[i];
            if (t <= 0) {
                continue;
            }
            double px = x + t * (dx + t * qx);
            double py = y + t * (dy + t * qy);
            double derivative = px * (dx + 2 * t * qx) + py * (dy + 2 * t * qy);
            if (entering ? derivative < 0 : derivative > 0) {
                return t * duration;
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** Solves the straight-line circle crossing and returns the first requested entry or exit time. */
    private static double linear(double x, double y, double vx, double vy, double radius, double duration, boolean entering) {
        double speed = Math.hypot(vx, vy);
        if (speed == 0) {
            return Double.POSITIVE_INFINITY;
        }
        double ux = vx / speed;
        double uy = vy / speed;
        double along = -(x * ux + y * uy);
        double across = Math.abs(x * uy - y * ux);
        if (across >= radius) {
            return Double.POSITIVE_INFINITY;
        }
        double chord = Math.sqrt(radius - across) * Math.sqrt(radius + across);
        double travel = along + chord;
        if (entering && travel > 0) {
            double distance = Math.hypot(x, y);
            travel = (distance - radius) * ((distance + radius) / travel);
        }
        double t = travel / speed;
        return t > 0 && t <= duration ? t : Double.POSITIVE_INFINITY;
    }

    /** The roots of the derivative split the polynomial into monotone brackets. */
    private static int roots(double[] coefficients, int degree, double low, double high, double[] output) {
        while (degree > 0 && coefficients[degree] == 0) degree--;
        if (degree == 0) {
            return 0;
        }
        if (degree == 1) {
            double root = -coefficients[0] / coefficients[1];
            if (root < low || root > high) {
                return 0;
            }
            output[0] = root;
            return 1;
        }
        double[] derivative = new double[degree];
        for (int i = 1; i <= degree; i++) derivative[i - 1] = i * coefficients[i];
        double[] critical = new double[degree - 1];
        int count = roots(derivative, degree - 1, low, high, critical);
        Arrays.sort(critical, 0, count);
        int used = 0;
        double left = low;
        double fLeft = evaluate(coefficients, degree, left);
        for (int i = 0; i <= count && used < degree; i++) {
            double right = i == count ? high : critical[i];
            double fRight = evaluate(coefficients, degree, right);
            if (right > left && ((fLeft < 0 && fRight > 0) || (fLeft > 0 && fRight < 0))) {
                double bottom = left;
                double top = right;
                for (int iteration = 0; iteration < 55; iteration++) {
                    double mid = (bottom + top) * 0.5;
                    if ((evaluate(coefficients, degree, mid) < 0) == (fLeft < 0)) {
                        bottom = mid;
                    }
                    else {
                        top = mid;
                    }
                }
                output[used++] = (bottom + top) * 0.5;
            } else if (right > left && fRight == 0) {
                output[used++] = right;
            }
            left = right;
            fLeft = fRight;
        }
        return used;
    }

    /** Evaluates the scaled polynomial used to bracket a swept radial boundary event. */
    private static double evaluate(double[] coefficients, int degree, double time) {
        double value = coefficients[degree];
        for (int i = degree - 1; i >= 0; i--) value = Math.fma(value, time, coefficients[i]);
        return value;
    }
}
