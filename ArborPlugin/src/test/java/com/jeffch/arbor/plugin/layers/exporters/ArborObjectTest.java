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

import com.jeffch.arbor.scene.Woodland;
import org.junit.jupiter.api.Test;
import org.pepsoft.minecraft.Material;

import javax.vecmath.Point3i;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ArborObjectTest {
    @Test
    void arborsUpBecomesWorldPaintersUpAndFacingsStay() {
        ArborObject object = new ArborObject(new Woodland.Tree(100, 64, 200, List.of(
                new Woodland.Block(0, 0, 0, "minecraft:oak_log[axis=y]"),
                new Woodland.Block(1, 5, 2, "minecraft:oak_stairs[facing=north,half=bottom,shape=straight]"))));

        assertEquals(new Point3i(0, 0, 0), object.getOffset());
        assertEquals(new Point3i(2, 3, 6), object.getDimensions()); // x, then Arbor's z, then height
        Material stair = object.getMaterial(1, 2, 5);
        assertEquals("minecraft:oak_stairs", stair.name);
        assertEquals("north", stair.getProperty("facing"));
        assertEquals("minecraft:oak_log", object.getMaterial(0, 0, 0).name);
        assertFalse(object.getMask(1, 0, 0));
    }
}
