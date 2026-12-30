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

package com.jeffch.arbor.plugin.layers.exporters;

import com.jeffch.arbor.scene.Obstacles;
import org.jspecify.annotations.Nullable;
import org.pepsoft.minecraft.Material;
import org.pepsoft.worldpainter.Dimension;
import org.pepsoft.worldpainter.exporting.MinecraftWorld;

import java.awt.*;
import java.util.stream.IntStream;

/**
 * What stands above the ground of a region before any Arbor tree is placed in it, as the shade that other layers'
 * blocks cast over the trees. Taken as a copy, so the layer's own trees, placed later, never shade each other twice.
 */
final class RegionBlocks implements Obstacles {
    private static final int BUCKET = 16;

    private final Rectangle area;
    private final int ceiling;
    private final byte[] @Nullable [] columns;
    private final int[] floors;
    private final boolean[] buckets;
    private final int bucketsAcross;

    /**
     * @param tallest How far above the ground to look, in blocks.
     */
    RegionBlocks(MinecraftWorld world, Dimension dimension, Rectangle area, int tallest, int maxHeight) {
        this.area = new Rectangle(area);
        columns = new byte[area.width * area.height][];
        floors = new int[columns.length];
        bucketsAcross = (area.width + BUCKET - 1) / BUCKET;
        buckets = new boolean[bucketsAcross * ((area.height + BUCKET - 1) / BUCKET)];
        int top = 0;
        int[] highest = new int[area.height];
        IntStream.range(0, area.height).parallel().forEach(row -> {
            int z = area.y + row;
            for (int column = 0; column < area.width; column++) {
                int x = area.x + column;
                int ground = dimension.getIntHeightAt(x, z);
                if (ground == Integer.MIN_VALUE) {
                    continue;
                }
                int from = ground + 1;
                int to = Math.min(Math.min(maxHeight - 1, ground + tallest), world.getHighestNonAirBlock(x, z));
                byte[] found = null;
                int last = -1;
                for (int y = from; y <= to; y++) {
                    int medium = medium(world.getMaterialAt(x, z, y));
                    if (medium != NONE) {
                        if (found == null) {
                            found = new byte[to - from + 1];
                        }
                        found[y - from] = (byte) medium;
                        last = y - from;
                    }
                }
                if (found != null) {
                    int index = row * area.width + column;
                    columns[index] = java.util.Arrays.copyOf(found, last + 1);
                    floors[index] = from;
                    buckets[row / BUCKET * bucketsAcross + column / BUCKET] = true;
                    highest[row] = Math.max(highest[row], from + last);
                }
            }
        });
        for (int value : highest) {
            top = Math.max(top, value);
        }
        ceiling = top + 1;
    }

    private static int medium(Material material) {
        if (material.veryInsubstantial || material.watery) {
            return NONE;
        }
        return material.name.endsWith("leaves") || Room.isConquestFoliage(material) ? LEAF : SOLID;
    }

    @Override
    public int at(int x, int y, int z) {
        if (!area.contains(x, z)) {
            return NONE;
        }
        int index = (z - area.y) * area.width + (x - area.x);
        byte[] column = columns[index];
        int at = y - floors[index];
        return column == null || at < 0 || at >= column.length ? NONE : column[at];
    }

    @Override
    public boolean any(int x0, int z0, int x1, int z1) {
        for (int bz = Math.max(0, (z0 - area.y) / BUCKET); bz <= Math.min((area.height - 1) / BUCKET, Math.floorDiv(z1 - area.y, BUCKET)); bz++) {
            for (int bx = Math.max(0, (x0 - area.x) / BUCKET); bx <= Math.min((area.width - 1) / BUCKET, Math.floorDiv(x1 - area.x, BUCKET)); bx++) {
                if (buckets[bz * bucketsAcross + bx]) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public int ceiling() {
        return ceiling;
    }
}
