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
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.skeleton.Branch;
import com.jeffch.arbor.skeleton.GenerationBudget;
import com.jeffch.arbor.skeleton.Skeleton;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Converts spines into full blocks, walls, fences and fence gates.
 */
public final class WoodVoxelizer {
    private WoodVoxelizer() {
    }

    /**
     * Voxelizes wood, using fallback shapes for any shape the tree blocks turn off. When leaf density is given, bare
     * thin tips outside the canopy are left out.
     *
     * @param skeleton     Branches to voxelize.
     * @param preset       Preset whose settings and blocks are used.
     * @param grid         Grid that receives the shapes.
     * @param budget       Work limit, charged for every voxel examined.
     * @param density      Leaf density, used to trim bare tips and choose saplings; may be empty.
     * @param availability Which shapes the tree blocks allow.
     */
    public static void apply(Skeleton skeleton, SpeciesPreset preset, long seed, ShapeGrid grid, GenerationBudget budget, @Nullable DensityField density, ShapeAvailability availability) {
        apply(skeleton, preset, seed, grid, budget, density, availability, false);
    }

    /**
     * As above.
     *
     * @param dead Whether it is a dead tree's wood, which has no leaves to hide it and lies in separate pieces.
     */
    public static void apply(Skeleton skeleton, SpeciesPreset preset, long seed, ShapeGrid grid, GenerationBudget budget,
                             @Nullable DensityField density, ShapeAvailability availability, boolean dead) {
        skeleton = woodOnly(skeleton, preset);
        WoodContext context = new WoodContext(skeleton, preset, seed, grid, budget, density, availability, dead);
        LogRasterizer logs = new LogRasterizer(context);
        WallPlacer walls = new WallPlacer(context);
        FencePlacer fences = new FencePlacer(context);
        for (int i = 0; i < skeleton.branches().size(); i++) {
            logs.rasterizeFull(skeleton.branches().get(i), i);
        }
        new LogBridges(context, logs.owners()).connectFullBlocks();
        for (Branch branch : skeleton.branches()) {
            walls.rasterizeWalls(branch);
        }
        for (Branch branch : skeleton.branches()) {
            fences.rasterizeThin(branch);
        }
        for (Branch branch : skeleton.branches()) {
            walls.connectWalls(branch);
        }
        WallBridges.apply(grid);
        new SplitGates(context).placeSplitGates();
        new DeadBushes(context).placeDeadBushes();
        if (context.tracksTrunkSurface()) {
            TrunkSmoother.apply(grid, logs.trunkClearance(), preset.shapes(), seed, budget, availability);
        }
        for (Branch branch : skeleton.branches()) {
            logs.markCutEnd(branch);
        }
        FenceConnections.apply(grid);
    }

    /**
     * Levels with wood turned off only guide leaves and plants.
     *
     * @param skeleton The whole tree.
     * @param preset   Preset whose levels may turn wood off.
     */
    static Skeleton woodOnly(Skeleton skeleton, SpeciesPreset preset) {
        List<Branch> wood = skeleton.branches().stream().filter(branch -> preset.levels().get(Math.min(branch.level(), preset.levels().size() - 1)).wood()).toList();
        return wood.size() == skeleton.branches().size() ? skeleton : new Skeleton(skeleton.treeHeight(), wood);
    }
}
