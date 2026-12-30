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

package com.jeffch.arbor.shape;

import com.jeffch.arbor.foliage.DensityField;
import com.jeffch.arbor.math.TreeRandom;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.skeleton.GenerationBudget;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Marks dense tangles of thin branches with a dead bush, or a sapling among leaves.
 */
final class DeadBushes {
    private final WoodContext context;
    private final VoxelSettings settings;
    private final long seed;
    private final ShapeGrid grid;
    private final GenerationBudget budget;
    private final @Nullable DensityField density;
    private final ShapeAvailability availability;

    /**
     * @param context The voxelization's shared state and rules.
     */
    DeadBushes(WoodContext context) {
        this.context = context;
        settings = context.settings;
        seed = context.seed;
        grid = context.grid;
        budget = context.budget;
        density = context.density;
        availability = context.availability;
    }

    /**
     * Marks dense tangles of thin branches, generally with a bush resting on a fence.
     */
    void placeDeadBushes() {
        if (settings.deadBushChance() <= 0) {
            return;
        }
        List<Long> crowded = new ArrayList<>();
        for (long key : grid.sortedKeys()) {
            int x = ShapeGrid.keyX(key);
            int y = ShapeGrid.keyY(key);
            int z = ShapeGrid.keyZ(key);
            if (grid.get(x, y, z) instanceof Shape.Fence) {
                budget.charge(27);
                if (thinNeighbors(x, y, z) >= settings.deadBushDensity()) {
                    crowded.add(key);
                }
            }
        }
        for (long key : crowded) {
            int x = ShapeGrid.keyX(key);
            int y = ShapeGrid.keyY(key);
            int z = ShapeGrid.keyZ(key);
            TreeRandom random = TreeRandom.forPath(seed, "bush/" + x + "," + y + "," + z);
            if (!random.chance(settings.deadBushChance())) {
                continue;
            }
            Shape plant;
            if (random.chance(settings.deadBushOffFenceChance())) {
                plant = clusterPlant(x, y, z);
                if (plant != null) {
                    grid.put(x, y, z, plant);
                }
            } else if (grid.get(x, y + 1, z) == null && (plant = clusterPlant(x, y + 1, z)) != null) {
                grid.put(x, y + 1, z, plant);
            }
        }
        context.checkVoxelLimit();
    }

    /**
     * A branch cluster reads as a sapling among leaves and a dead bush when bare. A sapling that is off becomes
     * a dead bush, and a dead bush that is off leaves the cluster as it was, so this can return null.
     */
    private Shape clusterPlant(int x, int y, int z) {
        boolean leafy = availability.leaves() && density != null && !density.isEmpty() && settings.saplingLeafDensity() > 0 && density.get(x, y, z) >= settings.saplingLeafDensity();
        if (leafy && availability.sapling()) {
            return new Shape.Sapling();
        }
        return availability.deadBush() ? new Shape.DeadBush() : null;
    }

    /**
     * How many of the 26 surrounding voxels hold a fence or fence gate.
     */
    private int thinNeighbors(int x, int y, int z) {
        int count = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    Shape shape = grid.get(x + dx, y + dy, z + dz);
                    if (shape instanceof Shape.Fence || shape instanceof Shape.FenceGate) {
                        count++;
                    }
                }
            }
        }
        return count;
    }
}
