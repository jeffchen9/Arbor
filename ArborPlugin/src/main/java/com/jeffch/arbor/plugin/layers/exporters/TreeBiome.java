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

import com.jeffch.arbor.scene.CrownBiome;
import com.jeffch.arbor.scene.Woodland;
import org.pepsoft.minecraft.Chunk;
import org.pepsoft.worldpainter.exporting.MinecraftWorld;

/**
 * Sets the biome of a placed tree's crown, in the world's own 4 by 4 by 4 cells.
 */
final class TreeBiome {
    private TreeBiome() {
    }

    /**
     * Sets the cells of the tree's crown to its biome, if it has one. Cells in chunks the world does not hold, and cells
     * above or below the world, are left alone.
     */
    static void apply(MinecraftWorld world, Woodland.Tree tree) {
        if (tree.biome() == null) {
            return;
        }
        String biome = tree.biome().contains(":") ? tree.biome() : "minecraft:" + tree.biome();
        int low = Math.floorDiv(world.getMinHeight(), CrownBiome.CELL);
        int high = Math.floorDiv(world.getMaxHeight() - 1, CrownBiome.CELL);
        for (int[] cell : CrownBiome.cells(tree)) {
            if (cell[1] < low || cell[1] > high) {
                continue;
            }
            int chunkX = Math.floorDiv(cell[0], 4);
            int chunkZ = Math.floorDiv(cell[2], 4);
            if (!world.isChunkPresent(chunkX, chunkZ)) {
                continue;
            }
            Chunk chunk = world.getChunkForEditing(chunkX, chunkZ);
            if (chunk != null && chunk.isNamedBiomesSupported()) {
                chunk.setNamedBiome(Math.floorMod(cell[0], 4), cell[1], Math.floorMod(cell[2], 4), biome);
            }
        }
    }
}
