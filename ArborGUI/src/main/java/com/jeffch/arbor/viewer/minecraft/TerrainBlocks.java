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

package com.jeffch.arbor.viewer.minecraft;

import com.jeffch.arbor.scene.Terrain;

import java.util.ArrayList;
import java.util.List;

/**
 * The ground of a forest scene as Minecraft blocks: a grass block on top of every column with dirt below, down to a few
 * blocks under the lowest column. Only the faces that can be seen are listed: each column's top, the sides of a column
 * that stands above its neighbour, the outer sides of the scene and its bottom.
 */
public final class TerrainBlocks {
    /**
     * How many blocks of dirt reach below the lowest column's grass block, so the edges of the scene read as solid
     * ground.
     */
    public static final int SKIRT = 3;
    /**
     * The four sides, with the step to the neighbour each faces: {dx, dz}.
     */
    private static final ModelQuad.Direction3[] SIDES = {ModelQuad.Direction3.EAST, ModelQuad.Direction3.WEST,
            ModelQuad.Direction3.SOUTH, ModelQuad.Direction3.NORTH};
    private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private TerrainBlocks() {
    }

    /**
     * The y of each column's grass block, x fastest: the block just under where a tree planted on the column has its
     * foot, {@code floor(heightAt(x + 0.5, z + 0.5))}.
     *
     * @param terrain The ground.
     */
    public static int[] tops(Terrain terrain) {
        int size = terrain.size();
        int[] tops = new int[size * size];
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                tops[z * size + x] = (int) Math.floor(terrain.heightAt(x + 0.5, z + 0.5)) - 1;
            }
        }
        return tops;
    }

    /**
     * The visible faces of the columns.
     *
     * @param size Width and depth in columns.
     * @param tops The y of each column's grass block, x fastest, as from {@link #tops}.
     */
    public static List<Face> faces(int size, int[] tops) {
        int bottom = Integer.MAX_VALUE;
        for (int top : tops) {
            bottom = Math.min(bottom, top);
        }
        bottom -= SKIRT;
        List<Face> faces = new ArrayList<>();
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int top = tops[z * size + x];
                faces.add(new Face(x, top, z, ModelQuad.Direction3.UP, true));
                faces.add(new Face(x, bottom, z, ModelQuad.Direction3.DOWN, top == bottom));
                for (int side = 0; side < SIDES.length; side++) {
                    int nx = x + STEPS[side][0];
                    int nz = z + STEPS[side][1];
                    boolean inside = nx >= 0 && nx < size && nz >= 0 && nz < size;
                    // Outside the scene, the sides show all the way down to the bottom.
                    int neighbour = inside ? tops[nz * size + nx] : bottom - 1;
                    for (int y = Math.max(neighbour + 1, bottom); y <= top; y++) {
                        faces.add(new Face(x, y, z, SIDES[side], y == top));
                    }
                }
            }
        }
        return faces;
    }

    /**
     * One visible block face.
     *
     * @param side  Which face of the block.
     * @param grass Whether the block is the column's grass block; otherwise it is dirt.
     */
    public record Face(int x, int y, int z, ModelQuad.Direction3 side, boolean grass) {
    }
}
