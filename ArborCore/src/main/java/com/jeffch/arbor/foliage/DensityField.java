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

package com.jeffch.arbor.foliage;

import java.util.Arrays;

/**
 * Leaf density per voxel, stored with x fastest, then y, then z, and a one-voxel zero border.
 */
public final class DensityField {
    private static final DensityField EMPTY = new DensityField(new int[3], new int[3], new float[0]);

    private final int[] min;
    private final int[] size;
    private final float[] data;
    private final byte[] owner;

    /**
     * @param min  World position of the first voxel.
     * @param size Voxels along x, y and z.
     * @param data Density of each voxel, from 0 to 1.
     */
    public DensityField(int[] min, int[] size, float[] data) {
        this(min, size, data, new byte[0]);
    }

    /**
     * @param min   World position of the first voxel.
     * @param size  Voxels along x, y and z.
     * @param data  Density of each voxel, from 0 to 1.
     * @param owner The leaf generator that contributes most to each voxel, as its index plus 1 (0 for none), or empty
     *              when unknown. Only a guide for viewers; it does not take part in equals.
     */
    public DensityField(int[] min, int[] size, float[] data, byte[] owner) {
        this.min = min;
        this.size = size;
        this.data = data;
        this.owner = owner;
    }

    public static DensityField empty() {
        return EMPTY;
    }

    /**
     * Which leaf generator gives each voxel most of its density, as the generator's index plus 1 (0 for none), in the
     * same order as {@link #data()}. Empty when not known. Generators past the 254th share the value 255.
     */
    public byte[] owners() {
        return owner;
    }

    /**
     * The density at a world voxel, or 0 outside the field.
     *
     * @param x World x.
     * @param y World y.
     * @param z World z.
     */
    public double get(int x, int y, int z) {
        int dx = x - min[0];
        int dy = y - min[1];
        int dz = z - min[2];
        if (data.length == 0 || dx < 0 || dy < 0 || dz < 0 || dx >= size[0] || dy >= size[1] || dz >= size[2]) {
            return 0;
        }
        return data[dx + size[0] * (dy + size[1] * dz)];
    }

    public int[] min() {
        return min.clone();
    }

    public int[] dimensions() {
        return size.clone();
    }

    public float[] data() {
        return data;
    }

    public boolean isEmpty() {
        return data.length == 0;
    }

    /**
     * A copy of this field with each voxel's density multiplied by a factor; empty voxels are skipped and this field
     * is not changed.
     *
     * @param factor Multiplier for the voxel at a world position, from 0 to 1.
     */
    public DensityField scaled(VoxelFactor factor) {
        float[] result = data.clone();
        for (int z = 0; z < size[2]; z++) {
            for (int y = 0; y < size[1]; y++) {
                for (int x = 0; x < size[0]; x++) {
                    int index = x + size[0] * (y + size[1] * z);
                    if (result[index] > 0) {
                        result[index] = (float) (result[index] * factor.at(min[0] + x, min[1] + y, min[2] + z));
                    }
                }
            }
        }
        return new DensityField(min, size, result, owner);
    }

    /**
     * Equal when position, size and every voxel match, which lets tests check that generation is repeatable.
     *
     * @param other Object to compare with.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof DensityField field
                && Arrays.equals(min, field.min)
                && Arrays.equals(size, field.size)
                && Arrays.equals(data, field.data);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * Arrays.hashCode(min) + Arrays.hashCode(size)) + Arrays.hashCode(data);
    }

    /**
     * A multiplier for one voxel.
     */
    @FunctionalInterface
    public interface VoxelFactor {
        /**
         * The multiplier for a voxel.
         *
         * @param x World x.
         * @param y World y.
         * @param z World z.
         */
        double at(int x, int y, int z);
    }
}
