/*
 *     Arbor: Procedural Voxel Tree Generation.
 *     Copyright (C) 2026  Jeff Chen
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.jeffch.arbor.math;

/**
 * Immutable 3D vector in block units.
 *
 * @param x the east-west coordinate, in blocks; positive is east.
 * @param y the vertical coordinate, in blocks; positive is up.
 * @param z the north-south coordinate, in blocks; positive is south.
 */
public record Vector3d(double x, double y, double z) {
    public static final Vector3d ZERO = new Vector3d(0, 0, 0);
    public static final Vector3d UP = new Vector3d(0, 1, 0);

    /**
     * Add vectors.
     *
     * @param other the other vector.
     * @return the sum vector.
     */
    public Vector3d add(Vector3d other) {
        return new Vector3d(x + other.x, y + other.y, z + other.z);
    }

    /**
     * Subtract vectors.
     *
     * @param other the other vector.
     * @return the difference vector.
     */
    public Vector3d sub(Vector3d other) {
        return new Vector3d(x - other.x, y - other.y, z - other.z);
    }

    /**
     * Multiply vector by a scalar.
     *
     * @param a the scalar.
     * @return the scaled vector.
     */
    public Vector3d scale(double a) {
        return new Vector3d(x * a, y * a, z * a);
    }

    /**
     * Get the cross product.
     *
     * @param other the other vector.
     * @return the dot product.
     */
    public double dot(Vector3d other) {
        return x * other.x + y * other.y + z * other.z;
    }

    /**
     * Get the cross product.
     *
     * @param other the other vector.
     * @return the cross product.
     */
    public Vector3d cross(Vector3d other) {
        return new Vector3d(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x);
    }

    /**
     * Get the norm of the vector.
     *
     * @return the norm.
     */
    public double length() {
        return Math.sqrt(dot(this));
    }

    /**
     * Get the unit vector, or zero when this vector has no usable length.
     *
     * @return the unit vector.
     */
    public Vector3d normalized() {
        double length = length();
        return length < 1e-12 ? ZERO : scale(1 / length);
    }

    public Vector3d lerp(Vector3d other, double t) {
        return add(other.sub(this).scale(t));
    }
}
