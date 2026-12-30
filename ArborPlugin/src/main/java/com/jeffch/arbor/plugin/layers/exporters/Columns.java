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

import java.awt.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.IntBinaryOperator;

/**
 * One number per column of the map, such as its height, read once and kept. Reading it from the dimension takes locks,
 * which trees growing side by side would spend much of their time waiting for.
 */
final class Columns {
    private static final int PATCH = 64;
    /**
     * How far around the exported area values are kept. Further out, each is read anew.
     */
    private static final int MARGIN = 512;
    private final IntBinaryOperator source;
    private final int x0;
    private final int y0;
    private final int across;
    private final int down;
    private final AtomicReferenceArray<int[]> patches;

    Columns(Rectangle area, IntBinaryOperator source) {
        this.source = source;
        x0 = area.x - MARGIN;
        y0 = area.y - MARGIN;
        across = (area.width + 2 * MARGIN) / PATCH + 1;
        down = (area.height + 2 * MARGIN) / PATCH + 1;
        patches = new AtomicReferenceArray<>(across * down);
    }

    int at(int x, int y) {
        int column = Math.floorDiv(x - x0, PATCH);
        int row = Math.floorDiv(y - y0, PATCH);
        if (column < 0 || row < 0 || column >= across || row >= down) {
            return source.applyAsInt(x, y);
        }
        int index = row * across + column;
        int[] patch = patches.getAcquire(index);
        if (patch == null) {
            // Two threads may both read a patch, which comes out the same.
            int left = x0 + column * PATCH;
            int top = y0 + row * PATCH;
            patch = new int[PATCH * PATCH];
            Arrays.setAll(patch, i -> source.applyAsInt(left + i % PATCH, top + i / PATCH));
            patches.setRelease(index, patch);
        }
        return patch[Math.floorMod(y - y0, PATCH) * PATCH + Math.floorMod(x - x0, PATCH)];
    }
}
