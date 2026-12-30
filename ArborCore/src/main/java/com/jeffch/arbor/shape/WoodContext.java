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
import com.jeffch.arbor.math.Vector3d;
import com.jeffch.arbor.preset.FlareSettings;
import com.jeffch.arbor.preset.SpeciesPreset;
import com.jeffch.arbor.preset.VoxelSettings;
import com.jeffch.arbor.skeleton.*;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One wood voxelization's shared state, and the rules every wood placer asks: which shape class a segment gets, and
 * where leaves hide wood.
 */
final class WoodContext {
    private static final int MAX_WOOD_VOXELS = 2_000_000;
    private static final double THICKNESS_SPREAD = 0.35;
    private static final int CANOPY_CLUSTER = 4;
    private static final int CANOPY_REACH = 2;

    final Skeleton skeleton;
    final SpeciesPreset preset;
    final VoxelSettings settings;
    final long seed;
    final ShapeGrid grid;
    final GenerationBudget budget;
    final @Nullable DensityField density;
    final ShapeAvailability availability;
    final boolean dead;
    private final Map<String, Double> thicknessFactors = new HashMap<>();

    /**
     * @param skeleton     Branches to voxelize, with leaf-only levels already removed.
     * @param preset       Preset whose settings and blocks are used.
     * @param grid         Grid that receives the shapes.
     * @param budget       Work limit, charged for every voxel examined.
     * @param density      Leaf density, used to trim bare tips and choose saplings; may be empty.
     * @param availability Which shapes the tree blocks allow.
     * @param dead         Whether it is a dead tree's wood, which has no leaves to hide it and lies in separate pieces.
     */
    WoodContext(Skeleton skeleton, SpeciesPreset preset, long seed, ShapeGrid grid, GenerationBudget budget, @Nullable DensityField density, ShapeAvailability availability, boolean dead) {
        this.dead = dead;
        this.availability = availability;
        this.budget = budget;
        this.density = density;
        this.skeleton = skeleton;
        this.preset = preset;
        this.seed = seed;
        this.grid = grid;
        settings = preset.shapes();
    }

    /**
     * Whether the trunk's true surface must be measured, for smoothing or button burls.
     */
    boolean tracksTrunkSurface() {
        return settings.smoothTrunk() || settings.buttonChance() > 0;
    }

    /**
     * Thin ends become leaves only on trees that have leaves, and leaf blocks, to imply them.
     *
     * @param branch Branch to check.
     */
    int impliedStart(Branch branch) {
        double radius = preset.leaves().isEmpty() || !availability.leaves() ? 0 : settings.impliedRadius();
        return ImpliedTips.tailStart(branch, radius);
    }

    /**
     * Whether a voxel is leafy enough to hide wood. Always true when the tree has no leaves or the setting is off.
     */
    boolean inCanopy(int x, int y, int z) {
        return !availability.leaves() || density == null || density.isEmpty() || settings.tipCanopyDensity() <= 0 || density.get(x, y, z) >= settings.tipCanopyDensity();
    }

    /**
     * The shape class of a segment after fallbacks, or null when the segment is left out.
     *
     * @param branch  Branch the segment belongs to.
     * @param segment Index of the segment.
     * @param arc     Distance along the branch to the segment's start.
     */
    ShapeClass segmentClass(Branch branch, int segment, double arc) {
        return availability.woodClass(wantedClass(branch, segment, arc), branch.level() == 0);
    }

    /**
     * The shape a segment's radius calls for before fallbacks: a full block, a wall or a fence. The radius is varied per
     * branch and widened by root flares near the base.
     *
     * @param branch  Branch the segment belongs to.
     * @param segment Index of the segment.
     * @param arc     Distance along the branch to the segment's start.
     */
    ShapeClass wantedClass(Branch branch, int segment, double arc) {
        double radius = Math.max(branch.nodes().get(segment).radius(), branch.nodes().get(segment + 1).radius());
        if (keepsTrunkWhole(branch) && radius < settings.trunkFullRadius()) {
            return radius >= settings.wallRadius() ? ShapeClass.WALL : ShapeClass.FENCE;
        }
        radius *= thicknessFactor(branch);
        FlareSettings flares = flares(branch);
        if (flares.radius() > 0 && flares.height() > 0 && arc < flares.height() * scale()) {
            radius *= 1 + flares.radius() * StrictMath.pow(1 - arc / (flares.height() * scale()), flares.pinch());
        }
        if (radius >= settings.fullRadius()) {
            return ShapeClass.FULL;
        }
        return radius >= settings.wallRadius() ? ShapeClass.WALL : ShapeClass.FENCE;
    }

    /**
     * Shifts where each side branch changes shape class, so equal branches do not all change at one radius.
     *
     * @param branch Branch to look up.
     */
    private double thicknessFactor(Branch branch) {
        double randomness = settings.voxelRandomness();
        if (randomness <= 0 || branch.level() == 0) {
            return 1;
        }
        return thicknessFactors.computeIfAbsent(branch.pathId(), path -> 1 + randomness * THICKNESS_SPREAD * (2 * TreeRandom.forPath(seed, path + "#thickness").nextDouble() - 1));
    }

    /**
     * A trunk drawn in walls and fences must read as one column, so it gets no gaps or gates.
     *
     * @param branch Branch to check.
     */
    boolean keepsTrunkWhole(Branch branch) {
        return branch.level() == 0 && settings.trunkFullRadius() > 0;
    }

    /**
     * The tree's size scale.
     */
    double scale() {
        return preset.tree().sizeScale();
    }

    /**
     * The root flare settings of a branch's level.
     *
     * @param branch Branch to look up.
     */
    FlareSettings flares(Branch branch) {
        return preset.levels().get(Math.min(branch.level(), preset.levels().size() - 1)).flares();
    }

    /**
     * Stops generation when there is too much wood.
     */
    void checkVoxelLimit() {
        if (grid.size() > MAX_WOOD_VOXELS) {
            throw new GenerationLimitException("tree exceeds the limit of " + MAX_WOOD_VOXELS + " wood voxels");
        }
    }

    /**
     * With {@code trimToCanopy}, the wall and fence segments to draw: up to the last node with leaves at or above it,
     * so nothing pokes out of the crown. A trunk that never reaches the leaves stays whole, and a side branch that
     * never does is left out.
     *
     * @param branch Branch to check.
     */
    int canopyEnd(Branch branch) {
        List<Node> nodes = branch.nodes();
        if (!settings.trimToCanopy() || !availability.leaves() || density == null || density.isEmpty() || settings.tipCanopyDensity() <= 0) {
            return nodes.size() - 1;
        }
        // The implied tail makes its own leaf puff, so it cannot count as reaching the canopy.
        for (int i = Math.min(nodes.size() - 1, impliedStart(branch)); i >= 0; i--) {
            Vector3d p = nodes.get(i).position();
            if (touchesCanopy((int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()))) {
                return i;
            }
        }
        return branch.level() == 0 ? nodes.size() - 1 : 0;
    }

    /**
     * A slim trunk can pass between leaves without its own blocks having any density, so neighbors count. It takes
     * a small cluster at or above this block: a lone speck is not canopy, and leaves only below mean it has poked out.
     */
    private boolean touchesCanopy(int x, int y, int z) {
        int found = 0;
        for (int dy = 0; dy <= CANOPY_REACH; dy++) {
            for (int dz = -CANOPY_REACH; dz <= CANOPY_REACH; dz++) {
                for (int dx = -CANOPY_REACH; dx <= CANOPY_REACH; dx++) {
                    if (inCanopy(x + dx, y + dy, z + dz) && ++found >= CANOPY_CLUSTER) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
