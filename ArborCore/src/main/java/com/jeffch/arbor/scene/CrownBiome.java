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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The 4 by 4 by 4 blocks of a world that a tree sets to its biome, which is how Minecraft stores biomes. A cell belongs to
 * the crown when it holds foliage, so the crown is rounded out to whole cells; and the cells between the lowest and the
 * highest of a column belong to it too, so the crown has no hollow inside.
 */
public final class CrownBiome {
    /**
     * Blocks along each side of a cell.
     */
    public static final int CELL = 4;

    private CrownBiome() {
    }

    /**
     * The cells of a tree's crown as {x, y, z}, each a block coordinate divided by {@value #CELL}, rounded down. Empty
     * for a tree without foliage.
     */
    public static List<int[]> cells(Woodland.Tree tree) {
        Map<Long, int[]> columns = new TreeMap<>();
        for (Woodland.Block block : tree.blocks()) {
            if (!block.foliage()) {
                continue;
            }
            int x = Math.floorDiv(tree.x() + block.x(), CELL);
            int y = Math.floorDiv(tree.base() + block.y(), CELL);
            int z = Math.floorDiv(tree.z() + block.z(), CELL);
            columns.merge((long) x << 32 | z & 0xFFFFFFFFL, new int[]{y, y}, (a, b) -> new int[]{Math.min(a[0], b[0]),
                    Math.max(a[1], b[1])});
        }
        List<int[]> cells = new ArrayList<>();
        columns.forEach((key, range) -> {
            for (int y = range[0]; y <= range[1]; y++) {
                cells.add(new int[]{(int) (key >> 32), y, (int) (long) key});
            }
        });
        return cells;
    }
}
