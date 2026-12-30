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

import org.junit.jupiter.api.Test;

import java.awt.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ColumnsTest {
    @Test
    void everyColumnKeepsItsOwnValue() {
        Columns columns = new Columns(new Rectangle(-512, 512, 512, 512), (x, y) -> x * 10_000 + y);
        // Inside, across the edges of what is kept, and far outside.
        for (int x = -1100; x < 600; x += 7) {
            for (int y = -100; y < 1700; y += 7) {
                assertEquals(x * 10_000 + y, columns.at(x, y));
            }
        }
    }
}
