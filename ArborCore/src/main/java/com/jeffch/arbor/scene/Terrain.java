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

package com.jeffch.arbor.scene;

import com.jeffch.arbor.math.ValueNoise3;
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.GroundPlane;

/**
 * The ground of a scene: a height for every block column, a general slope with Perlin-style hills over it. Column
 * {@code (x, z)} covers world x in [x, x + 1) and z in [z, z + 1); the surface of the column is at {@link #heightAt}.
 * Heights are never below 0.
 */
public final class Terrain {
    /**
     * Rough width of one hill in blocks.
     */
    private static final double HILL_SIZE = 28;
    private final int size;
    private final double[] heights;

    /**
     * Builds the terrain for these settings: the general slope, plus rolling hills from two octaves of value noise about
     * {@value #HILL_SIZE} blocks across, then shifted up so the lowest column is at 0. The same settings always give the
     * same terrain.
     *
     * @param settings Scene settings; the size, slope, roughness and seed are used.
     */
    public Terrain(SceneSettings settings) {
        size = settings.size();
        heights = new double[size * size];
        double rise = StrictMath.tan(StrictMath.toRadians(settings.slopeDegrees()));
        double heading = StrictMath.toRadians(settings.slopeHeading());
        double dx = -rise * StrictMath.cos(heading);
        double dz = -rise * StrictMath.sin(heading);
        ValueNoise3 noise = new ValueNoise3(settings.seed() * 0x9E3779B97F4A7C15L + 0x5DEECE66DL);
        double lowest = Double.POSITIVE_INFINITY;
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                double h = dx * (x + 0.5 - size / 2.0) + dz * (z + 0.5 - size / 2.0);
                if (settings.roughness() > 0) {
                    // The noise rarely strays far from 0.5, so its swing is doubled to make hills about `roughness` tall.
                    h += settings.roughness() * (2 * noise.at((x + 0.5) / HILL_SIZE, (z + 0.5) / HILL_SIZE, 0.5) - 0.5);
                }
                heights[z * size + x] = h;
                lowest = Math.min(lowest, h);
            }
        }
        for (int i = 0; i < heights.length; i++) {
            heights[i] -= lowest;
        }
    }

    /**
     * Width and depth in blocks.
     */
    public int size() {
        return size;
    }

    /**
     * Height of one column's surface.
     *
     * @param x Column x, from 0 to size - 1.
     * @param z Column z, from 0 to size - 1.
     */
    public double height(int x, int z) {
        return heights[z * size + x];
    }

    /**
     * Smoothly interpolated surface height at a world position; positions outside the scene use the nearest edge.
     *
     * @param x World x.
     * @param z World z.
     */
    public double heightAt(double x, double z) {
        double fx = Math.clamp(x - 0.5, 0, size - 1);
        double fz = Math.clamp(z - 0.5, 0, size - 1);
        int x0 = (int) Math.min(fx, size - 2);
        int z0 = (int) Math.min(fz, size - 2);
        double tx = fx - x0;
        double tz = fz - z0;
        double top = height(x0, z0) * (1 - tx) + height(x0 + 1, z0) * tx;
        double bottom = height(x0, z0 + 1) * (1 - tx) + height(x0 + 1, z0 + 1) * tx;
        return top * (1 - tz) + bottom * tz;
    }

    /**
     * Lowest and highest surface heights, as {min, max}.
     */
    public double[] range() {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (double h : heights) {
            low = Math.min(low, h);
            high = Math.max(high, h);
        }
        return new double[]{low, high};
    }

    /**
     * The ground plane that best fits the surface around a point, for growing a tree there.
     *
     * @param x      World x of the trunk.
     * @param z      World z of the trunk.
     * @param radius Distance in blocks around the trunk to fit.
     */
    public GroundPlane planeAt(double x, double z, double radius) {
        double r = Math.max(1, radius);
        double dhdx = (heightAt(x + r, z) - heightAt(x - r, z)) / (2 * r);
        double dhdz = (heightAt(x, z + r) - heightAt(x, z - r)) / (2 * r);
        return new GroundPlane(new Vector3d(-dhdx, 1, -dhdz));
    }
}
